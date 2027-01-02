#
# Copyright (c) 2026, David Uhden Collado
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

"""CI-only regressions for the manual release-suite source synchronizer."""

import importlib.util
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "sync_release_test_jobs", ROOT / "scripts/sync-release-test-jobs.py"
)
assert SPEC is not None and SPEC.loader is not None
SYNC = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(SYNC)


class ReleaseSuiteSynchronizationTest(unittest.TestCase):
    def setUp(self):
        # Start each mutation from the workflows that CI will actually load.
        self.source = (ROOT / ".github/workflows/test.yml").read_text(encoding="utf-8")
        self.release = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")

    def test_signing_identity_matches_the_reviewed_fingerprint_for_each_flavor(self):
        guide = (ROOT / "docs/android-release-signing.md").read_text(encoding="utf-8")
        for flavor in ("anon", "nero"):
            row = next(
                line for line in guide.splitlines() if line.startswith(f"| {flavor.upper()} |")
            )
            pin = row.split("`")[-2]
            self.assertRegex(pin, r"^[0-9a-f]{64}$")
            job = self.release.split(f"\n  sign-{flavor}:\n", 1)[1].split("    steps:", 1)[0]
            self.assertIn(f'EXPECTED_CERT_SHA256: "{pin}"', job)
        self.assertIn('"$CERT_SHA256" == "$EXPECTED_CERT_SHA256"', self.release)
        self.assertEqual(self.release.count("Unexpected minimum SDK or debuggable APK"), 2)

    def test_all_workflows_are_manual_dispatch_only(self):
        for path in sorted((ROOT / ".github/workflows").glob("*.yml")):
            with self.subTest(workflow=path.name):
                SYNC.require_manual_dispatch(path.read_text(encoding="utf-8"), path.name)

    def test_android_sdk_setup_jobs_preserve_preinstalled_sdk(self):
        for path in sorted((ROOT / ".github/workflows").glob("*.yml")):
            jobs = SYNC.job_map(path.read_text(encoding="utf-8").split("\njobs:\n", 1)[1])
            for name, job in jobs.items():
                if "uses: android-actions/setup-android@" in job:
                    commands = "\n".join(
                        line for line in job.splitlines() if not line.lstrip().startswith("#")
                    )
                    with self.subTest(workflow=path.name, job=name):
                        self.assertNotIn("/usr/local/lib/android", commands)
                        if "free-runner-disk.sh" in commands:
                            self.assertIn("free-runner-disk.sh --keep-android", commands)
        helper = (ROOT / ".github/scripts/free-runner-disk.sh").read_text(encoding="utf-8")
        self.assertIn("--keep-android", helper)
        self.assertIn("/usr/local/lib/android", helper)

    def test_every_workflow_preserves_owner_gate_and_pinned_actions(self):
        for path in sorted((ROOT / ".github/workflows").glob("*.yml")):
            text = path.read_text(encoding="utf-8")
            jobs = SYNC.job_map(text.split("\njobs:\n", 1)[1])
            authorize = jobs["authorize"]
            with self.subTest(workflow=path.name, check="authorize"):
                self.assertEqual(SYNC.job_permissions(authorize, "authorize"), {})
                stripped = SYNC.strip_comments(authorize)
                self.assertIn("github.actor == github.repository_owner", stripped)
                self.assertIn("github.triggering_actor == github.repository_owner", stripped)
            for name, job in jobs.items():
                if name == "authorize":
                    continue
                with self.subTest(workflow=path.name, job=name):
                    self.assertIn("authorize", SYNC.job_needs(job, name))
            for line in SYNC.strip_comments(text).splitlines():
                match = re.search(r"\buses:\s*(\S+)", line)
                if match:
                    self.assertRegex(
                        match.group(1),
                        r"^[^@]+@[0-9a-f]{40}$",
                        f"{path.name}: unpinned action reference",
                    )

    def test_workflow_helper_scripts_are_used(self):
        directory = ROOT / ".github/scripts"
        workflows = "\n".join(
            path.read_text(encoding="utf-8")
            for path in sorted((ROOT / ".github/workflows").glob("*.yml"))
        )
        scripts = sorted(
            path for path in directory.iterdir() if path.suffix in {".sh", ".py"} and path.is_file()
        )
        self.assertTrue(scripts)
        for script in scripts:
            with self.subTest(script=script.name):
                self.assertIn(script.name, workflows)

    def test_setup_java_enforces_signature_verification(self):
        for workflow in (self.source, self.release):
            chunks = workflow.split("uses: actions/setup-java@")[1:]
            self.assertTrue(chunks)
            for chunk in chunks:
                with self.subTest(workflow=workflow[:40], chunk=chunk[:60]):
                    self.assertIn(
                        "verify-signature: true",
                        "\n".join(chunk.splitlines()[:8]),
                    )

    def test_each_variant_has_unit_lint_and_assembly_tasks(self):
        properties = (ROOT / "gradle.properties").read_text(encoding="utf-8")
        self.assertEqual(
            re.findall(
                r"(?m)^[ \t]*android\.onlyEnableUnitTestForTheTestedBuildType[ \t]*=[ \t]*(\S+)",
                properties,
            ),
            ["false"],
            "AGP must create JVM tests for every requested build type",
        )
        for workflow in (self.source, self.release):
            jobs = SYNC.job_map(workflow.split("\njobs:\n", 1)[1])
            for flavor in ("Anon", "Nero"):
                for build_type in ("Debug", "StageNet", "Release"):
                    variant = flavor + build_type
                    self.assertIn(f":app:test{variant}UnitTest", jobs["unit"])
                    self.assertIn(f":app:lint{variant}", jobs["lint"])
                    self.assertIn(f":app:assemble{variant}", jobs["assemble"])
            self.assertIn("scripts/check-debug-apk.py --splits", jobs["assemble"])
            self.assertIn("path: app/build/outputs/apk/*/debug/*.apk", jobs["assemble"])

    def test_lint_cache_is_read_only(self):
        lint = self.source.split("\n  lint:\n", 1)[1].split("\n  jni-contract:\n", 1)[0]
        self.assertIn("          cache-read-only: true\n", lint)
        source = self.source.replace(
            "          cache-read-only: true\n",
            f"          cache-read-only: {SYNC.DEFAULT_BRANCH_CACHE_READ_ONLY}\n",
            1,
        )
        self.assertNotEqual(source, self.source)
        with self.assertRaisesRegex(ValueError, "cache-read-only"):
            SYNC.synchronize(source, self.release)

    def test_signed_apk_verification_accepts_both_build_tools_formats(self):
        verify = self.release.split("name: Verify signed package identities and checksums", 1)[1]
        self.assertIn(
            "sed -En 's/^(Signer #1|V3\\.0 Signer:) certificate SHA-256 digest: //p'",
            verify,
        )
        self.assertIn(
            "sed -En 's/^(Signer #1|V3\\.0 Signer:) public key SHA-256 digest: //p'",
            verify,
        )
        for expected in (
            "Number of signers: 1",
            "Verified using v1 scheme (JAR signing): false",
            "Verified using v2 scheme (APK Signature Scheme v2): true",
            "Verified using v3 scheme (APK Signature Scheme v3): true",
            "Verified using v4 scheme (APK Signature Scheme v4): false",
            "Duplicate ZIP entries in",
        ):
            self.assertIn(expected, verify)

    def test_stable_release_uses_the_exact_main_tag_and_version(self):
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('versionName = "2.5.2"', gradle)
        self.assertRegex(gradle, r"(?m)^\s*versionCode = 15$")
        gate = self.release.split("  authorize:", 1)[1].split("  # BEGIN GENERATED TEST JOBS", 1)[0]
        self.assertIn('"$GITHUB_REF" != refs/heads/main', gate)
        self.assertIn('"$REQUESTED_TAG" != v2.5.2', gate)
        self.assertIn(
            '"$TAG" != "v$VERSION" || "$VERSION" != "2.5.2" || "$VERSION_CODE" != 15', self.release
        )
        self.assertIn(
            '"$HEAD_COMMIT" != "$TAG_COMMIT" ]] || [[ "$HEAD_COMMIT" != "$DISPATCH_SHA"',
            self.release,
        )
        self.assertEqual(self.release.count('git cat-file -t "refs/tags/${TAG}"'), 2)
        self.assertEqual(self.release.count('"$target_sdk" == "$ANDROID_TARGET_SDK"'), 2)
        self.assertIn(
            '[[ "$package_target_sdk" == "$ANDROID_TARGET_SDK" ]]',
            self.release,
        )
        self.assertIn("--draft --prerelease=false --latest=false", self.release)
        self.assertIn(
            '.draft == true and .prerelease == false and .tag_name == "v2.5.2"', self.release
        )
        self.assertIn('.name == "ANONERO 2.5.2"', self.release)

    def test_kotlin_pin_stays_within_codeql_extractor_support(self):
        catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
        match = re.search(r'(?m)^kotlin = "(\d+)\.(\d+)\.(\d+)"$', catalog)
        self.assertIsNotNone(match)
        assert match is not None
        self.assertLess(tuple(int(part) for part in match.groups()), (2, 4, 30))
        literal = ".".join(match.groups())
        build = (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn(
            f'classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:{literal}")',
            build,
        )
        for marker in (
            "com.android.tools.build:gradle",
            "com.android.application",
            "com.android.library",
        ):
            with self.subTest(marker=marker):
                self.assertNotIn(marker, build)
        agp = re.search(r'(?m)^agp = "(\d+\.\d+\.\d+)"$', catalog)
        self.assertIsNotNone(agp)
        assert agp is not None
        self.assertIn(
            f'classpath(listOf("com.android.tools", "build:gradle:{agp.group(1)}").joinToString("."))',
            build,
        )
        dependabot = (ROOT / ".github/dependabot.yml").read_text(encoding="utf-8")
        ignore = dependabot.split("\n    ignore:\n", 1)[1].split("\n    groups:\n", 1)[0]
        self.assertNotIn("versions:", ignore)
        self.assertEqual(ignore.count("- dependency-name:"), 3)
        for dependency in (
            "org.jetbrains.kotlin:kotlin-gradle-plugin",
            "org.jetbrains.kotlin.plugin.compose",
            "org.jetbrains.kotlin.plugin.serialization",
        ):
            with self.subTest(dependency=dependency):
                self.assertRegex(
                    ignore,
                    rf'- dependency-name: "{re.escape(dependency)}"\s+update-types:\s+'
                    r'- "version-update:semver-minor"\s+'
                    r'- "version-update:semver-major"\s+'
                    r'- "version-update:semver-patch"',
                )

    def test_mixed_flavor_artifacts_are_explicit(self):
        for workflow in (self.source, self.release):
            for expected in (
                "unit-test-reports-anon-nero-",
                "lint-reports-anon-nero-",
                "debug-apks-anon-nero-",
                "instrumented-api${{ matrix.api-level }}-anon-nero-reports-",
            ):
                with self.subTest(expected=expected):
                    self.assertIn(expected, workflow)
        for expected in (
            "release-lint-reports-anon-nero-",
            "anonero-signed-anon-nero-",
            "unsigned-anon-",
            "unsigned-nero-",
            "signed-anon-",
            "signed-nero-",
        ):
            with self.subTest(expected=expected):
                self.assertIn(expected, self.release)

    def test_debug_apk_upload_requires_successful_verification(self):
        for workflow in (self.source, self.release):
            upload = workflow.split("      - name: Upload debug APKs (ANON + NERO)\n", 1)[1]
            upload = upload.split("\n\n", 1)[0]
            self.assertNotIn("if: always()", upload)
            self.assertIn("if-no-files-found: error", upload)

    def test_publish_token_is_scoped_to_the_gh_step(self):
        publish = self.release.split("\n  publish:\n", 1)[1]
        self.assertNotIn("\n      GH_TOKEN:", publish)
        self.assertNotIn("\n      GH_REPO:", publish)
        self.assertIn("\n          GH_TOKEN: ${{ github.token }}\n", publish)
        self.assertIn("\n          GH_REPO: ${{ github.repository }}\n", publish)
        self.assertIn("for label in ANON NERO; do", publish)
        self.assertIn('expected+=("$flavor-release.apk")', publish)
        self.assertIn('expected+=("$label-$VERSION.apk")', publish)
        self.assertIn("expected 10 signed APK files", publish)
        self.assertIn("(.assets | length == 11)", publish)

    def test_signed_inventory_includes_version_aliases(self):
        self.assertIn(
            'cp "dist/$LABEL-$VERSION-universal.apk" "dist/$LABEL-$VERSION.apk"',
            self.release,
        )
        self.assertIn("(( ${#apks[@]} == 5 ))", self.release)
        self.assertIn("(( ${#files[@]} == 5 ))", self.release)
        self.assertIn(
            'cmp "$label-$VERSION.apk" "$label-$VERSION-universal.apk"',
            self.release,
        )

    def test_release_signing_jobs_are_isolated_and_secret_scoped(self):
        jobs = SYNC.job_map(self.release.split("\njobs:\n", 1)[1])
        for flavor, prefix in (("anon", "ANON"), ("nero", "NERO")):
            job = jobs[f"sign-{flavor}"]
            self.assertNotIn("actions/checkout@", job)
            self.assertNotIn("gradle/actions/", job)
            self.assertIn("permissions: {}", job)
            self.assertEqual(
                set(SYNC.secret_references(job, f"sign-{flavor}")),
                {
                    f"{prefix}_KEYSTORE_BASE64",
                    f"{prefix}_KEYSTORE_PASSWORD",
                    f"{prefix}_KEY_PASSWORD",
                },
            )
        mutated = self.release.replace(
            "KEYSTORE_BASE64: ${{ secrets.ANON_KEYSTORE_BASE64 }}",
            "KEYSTORE_BASE64: ${{ secrets.NERO_KEYSTORE_BASE64 }}",
            1,
        )
        with self.assertRaisesRegex(ValueError, "sign-anon must reference only"):
            SYNC.synchronize(self.source, mutated)
        with_checkout = self.release.replace(
            "      - &release_java\n",
            "      - name: Unsafe checkout\n"
            "        uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1\n"
            "      - &release_java\n",
            1,
        )
        with self.assertRaisesRegex(ValueError, "sign-anon must not check out"):
            SYNC.synchronize(self.source, with_checkout)

    def test_release_stops_for_review_of_the_verified_draft(self):
        job = self.release.split("\n  publish:\n", 1)[1]
        self.assertIn("environment: release", job)
        self.assertIn("gh api --paginate --slurp", job)
        self.assertIn('gh release create "$TAG" --verify-tag --draft', job)
        self.assertIn('diff -u "$RUNNER_TEMP/local-sums" "$RUNNER_TEMP/remote-sums"', job)
        self.assertNotIn("draft=false", job)
        self.assertNotIn("gh release edit", job)
        self.assertNotIn("--clobber", job)

    def test_every_native_download_is_verified_before_installation(self):
        for workflow, count in ((self.source, 2), (self.release, 3)):
            self.assertEqual(workflow.count("path: native-artifact"), count)
            self.assertEqual(
                workflow.count("digest-mismatch: error\n          path: native-artifact"), count
            )
            self.assertEqual(
                workflow.count("run: bash .github/scripts/install-native-archives.sh"), count
            )

    def test_partial_reruns_consume_the_producers_artifacts(self):
        for prefix, producer in (
            ("unsigned-anon", "build"),
            ("unsigned-nero", "build"),
            ("signed-anon", "sign-anon"),
            ("signed-nero", "sign-nero"),
            ("anonero-signed-anon-nero", "prepare"),
        ):
            job = self.release.split(f"\n  {producer}:\n", 1)[1].split("    steps:", 1)[0]
            self.assertIn("producer_attempt: ${{ github.run_attempt }}", job)
            name = "name: " + prefix + "-${{ github.run_id }}-"
            download = name + "${{ needs." + producer + ".outputs.producer_attempt }}"
            self.assertIn(download + "\n          digest-mismatch: error", self.release)
            self.assertEqual(self.release.count(name + "${{ github.run_attempt }}"), 1)

    def test_native_manifest_stays_outside_its_input_tree(self):
        for workflow in (self.source, self.release):
            stage = workflow.split("Stage native archives and build manifest", 1)[1].split(
                "Upload native archives", 1
            )[0]
            self.assertIn('mktemp "$RUNNER_TEMP/native-manifest.', stage)
            self.assertNotIn("> native-out/NATIVE-MANIFEST.txt", stage)
            self.assertLess(stage.index("find native-out"), stage.index('} > "$manifest"'))
            self.assertLess(
                stage.index("sha256sum --strict --check"), stage.index('mv -- "$manifest"')
            )

    def test_callable_entry_point_is_rejected(self):
        for source, release in (
            (self.source.replace("  workflow_dispatch:", "  workflow_call:"), self.release),
            (self.source, self.release.replace("  workflow_dispatch:", "  workflow_call:")),
        ):
            with self.assertRaisesRegex(ValueError, "only workflow_dispatch"):
                SYNC.synchronize(source, release)

    def test_environment_drift_is_rejected(self):
        release = self.release.replace("ANDROID_MIN_SDK: '29'", "ANDROID_MIN_SDK: '30'")
        with self.assertRaisesRegex(ValueError, "environment values differ"):
            SYNC.synchronize(self.source, release)

    def test_missing_required_job_is_rejected(self):
        source = self.source.replace("\n  native:\n", "\n  omitted-native:\n")
        with self.assertRaisesRegex(ValueError, "missing, duplicate or reserved"):
            SYNC.synchronize(source, self.release)

    def test_unsupported_cache_policy_is_rejected(self):
        source = self.source.replace("cache-jdk: false", "cache-jdk: true")
        with self.assertRaisesRegex(ValueError, "cache/ref format"):
            SYNC.synchronize(source, self.release)

    def test_lint_waits_for_unit_cache_and_keeps_independent_verdict(self):
        lint = self.source.split("\n  lint:\n", 1)[1].split("    runs-on:", 1)[0]
        self.assertIn("    needs: [authorize, unit]\n", lint)
        self.assertIn("    if: ${{ !cancelled() && needs.authorize.result == 'success' }}\n", lint)

    def test_release_excludes_gradle_dependency_caches(self):
        block = SYNC.generated_block(self.source)
        self.assertNotIn("cache: gradle", block)
        self.assertNotIn("cache-path:", block)
        self.assertEqual(
            block.count("cache-disabled: true"), block.count("uses: gradle/actions/setup-gradle@")
        )

    def test_unbound_checkout_reference_is_rejected(self):
        source = self.source.replace(SYNC.SOURCE_REF, "${{ github.ref }}")
        with self.assertRaisesRegex(ValueError, "cache/ref format"):
            SYNC.synchronize(source, self.release)

    def test_release_job_drift_is_restored_from_authoritative_suite(self):
        release = self.release.replace(
            "    name: Static contracts and policy checks",
            "    name: Drifted static checks",
        )
        self.assertNotEqual(release, self.release)
        self.assertEqual(SYNC.synchronize(self.source, release), self.release)

    def test_removed_generated_boundary_is_rejected(self):
        release = self.release.replace(SYNC.END, "")
        with self.assertRaisesRegex(ValueError, "exactly one generated block"):
            SYNC.synchronize(self.source, release)

    def test_signing_rejects_missing_instrumented_dependency(self):
        release = self.release.replace("[authorize, build, instrumented]", "[authorize, build]", 1)
        with self.assertRaisesRegex(ValueError, "sign-anon.*needs"):
            SYNC.synchronize(self.source, release)

    def test_signing_rejects_conditions_that_bypass_instrumentation(self):
        release = self.release.replace(
            "inputs.run_instrumented == true && needs.instrumented.result == 'success'",
            "always()",
        )
        with self.assertRaisesRegex(ValueError, "sign-anon.*if"):
            SYNC.synchronize(self.source, release)

    def test_signing_rejects_a_shared_production_environment(self):
        release = self.release.replace(
            "environment: android-nero-release", "environment: android-anon-release"
        )
        with self.assertRaisesRegex(ValueError, "sign-nero.*environment"):
            SYNC.synchronize(self.source, release)

    def test_extra_shared_job_is_rejected(self):
        source = self.source.rstrip() + (
            "\n\n  extra-job:\n"
            "    name: Extra job\n"
            "    needs: authorize\n"
            "    runs-on: ubuntu-latest\n"
            "    permissions:\n"
            "      contents: read\n"
            "    steps:\n"
            "      - run: echo extra\n"
        )
        with self.assertRaisesRegex(ValueError, "missing, duplicate or reserved"):
            SYNC.synchronize(source, self.release)

    def test_shared_job_must_depend_on_authorize(self):
        source = self.source.replace(
            "  i18n:\n    name: Localization and UI text\n    needs: authorize\n",
            "  i18n:\n    name: Localization and UI text\n    needs: unit\n",
            1,
        )
        self.assertNotEqual(source, self.source)
        with self.assertRaisesRegex(ValueError, "i18n must depend on authorize"):
            SYNC.synchronize(source, self.release)

    def test_shared_job_rejects_dynamic_secret_access(self):
        source = self.source.replace(
            "  i18n:\n    name: Localization and UI text\n",
            "  i18n:\n    name: Localization and UI text\n"
            "    env:\n"
            "      ALL_SECRETS: ${{ toJSON(secrets) }}\n",
            1,
        )
        self.assertNotEqual(source, self.source)
        with self.assertRaisesRegex(ValueError, "must not access secrets"):
            SYNC.synchronize(source, self.release)

    def test_authorize_and_prepare_gates_are_validated(self):
        source = self.source.replace(
            "    if: github.actor == github.repository_owner && github.triggering_actor == github.repository_owner",
            "    if: github.actor == github.repository_owner",
            1,
        )
        with self.assertRaisesRegex(ValueError, "authorize must preserve the owner condition"):
            SYNC.synchronize(source, self.release)
        extra_pre_suite = self.source.replace(
            "  unit:\n",
            "  extra-pre-suite:\n"
            "    name: Unexpected pre-suite job\n"
            "    needs: authorize\n"
            "    runs-on: ubuntu-latest\n"
            "    timeout-minutes: 1\n"
            "    permissions: {}\n"
            "    steps:\n"
            "      - run: echo extra\n\n"
            "  unit:\n",
            1,
        )
        with self.assertRaisesRegex(ValueError, "unexpected or missing pre-suite jobs"):
            SYNC.synchronize(extra_pre_suite, self.release)
        wrong_permissions = self.release.replace(
            "    permissions: {}\n    steps:\n      - name: Confirm repository owner and release selection",
            "    permissions:\n      contents: read\n    steps:\n      - name: Confirm repository owner and release selection",
            1,
        )
        with self.assertRaisesRegex(ValueError, "authorize must use empty permissions"):
            SYNC.synchronize(self.source, wrong_permissions)
        prepare_needs = self.release.replace(
            "    needs: [authorize, build, sign-anon, sign-nero]\n",
            "    needs: [authorize, build, sign-anon]\n",
            1,
        )
        with self.assertRaisesRegex(ValueError, "prepare must preserve its gate"):
            SYNC.synchronize(self.source, prepare_needs)
        prepare_condition = self.release.replace(
            "  prepare:\n    name: Prepare verified release assets\n",
            "  prepare:\n    name: Prepare verified release assets\n    if: always()\n",
            1,
        )
        with self.assertRaisesRegex(ValueError, "prepare must not override"):
            SYNC.synchronize(self.source, prepare_condition)
        prepare_permissions = self.release.replace(
            "  prepare:\n    name: Prepare verified release assets\n    needs: [authorize, build, sign-anon, sign-nero]\n    runs-on: ubuntu-latest\n    timeout-minutes: 15\n    permissions: {}\n",
            "  prepare:\n    name: Prepare verified release assets\n    needs: [authorize, build, sign-anon, sign-nero]\n    runs-on: ubuntu-latest\n    timeout-minutes: 15\n    permissions:\n      contents: read\n",
            1,
        )
        with self.assertRaisesRegex(ValueError, "prepare must use empty permissions"):
            SYNC.synchronize(self.source, prepare_permissions)

    def test_shared_job_rejects_write_or_missing_permissions(self):
        original = "    permissions:\n      contents: read\n"
        for replacement in (
            "    permissions:\n      contents: write\n",
            "    permissions:\n      contents: read\n      pull-requests: write\n",
            "    permissions: {}\n",
        ):
            with self.subTest(replacement=replacement):
                source = self.source.replace(original, replacement, 1)
                self.assertNotEqual(source, self.source)
                with self.assertRaisesRegex(ValueError, "unit must use read-only permissions"):
                    SYNC.synchronize(source, self.release)

    def test_shared_job_rejects_secrets(self):
        source = self.source.replace(
            "  i18n:\n    name: Localization and UI text\n",
            "  i18n:\n    name: Localization and UI text\n"
            "    env:\n"
            "      TEST_TOKEN: ${{ secrets.TEST_TOKEN }}\n",
            1,
        )
        self.assertNotEqual(source, self.source)
        with self.assertRaisesRegex(ValueError, "i18n must not access secrets"):
            SYNC.synchronize(source, self.release)

    def test_shared_job_rejects_unreviewed_cache_action(self):
        source = self.source.replace(
            "      - name: Check localization catalogs and hardcoded UI text\n",
            "      - uses: actions/cache/restore@0123456789abcdef0123456789abcdef01234567\n"
            "      - name: Check localization catalogs and hardcoded UI text\n",
            1,
        )
        self.assertNotEqual(source, self.source)
        with self.assertRaisesRegex(ValueError, "i18n.*cache/ref format"):
            SYNC.synchronize(source, self.release)

    def test_build_requires_the_test_gate(self):
        original = "    needs: [authorize, test]\n"
        for replacement in ("    needs: [authorize]\n", "    needs: [authorize, test, prepare]\n"):
            with self.subTest(replacement=replacement):
                release = self.release.replace(original, replacement, 1)
                self.assertNotEqual(release, self.release)
                with self.assertRaisesRegex(ValueError, "build must preserve its gate \\(needs\\)"):
                    SYNC.synchronize(self.source, release)

    def test_build_rejects_write_permissions_and_secrets(self):
        permissioned = self.release.replace(
            "    permissions:\n      contents: read\n    outputs:\n      producer_attempt",
            "    permissions:\n      contents: write\n    outputs:\n      producer_attempt",
            1,
        )
        self.assertNotEqual(permissioned, self.release)
        with self.assertRaisesRegex(ValueError, "build must use read-only permissions"):
            SYNC.synchronize(self.source, permissioned)
        with_secret = self.release.replace(
            "      - name: Build release APKs\n",
            "      - name: Build release APKs\n"
            "        env:\n"
            "          TEST_TOKEN: ${{ secrets.TEST_TOKEN }}\n",
            1,
        )
        self.assertNotEqual(with_secret, self.release)
        with self.assertRaisesRegex(ValueError, "build must not access secrets"):
            SYNC.synchronize(self.source, with_secret)

    def test_publish_requires_build_and_prepare_dependencies(self):
        original = "    needs: [authorize, build, prepare]\n"
        for replacement in ("    needs: [authorize, build]\n", "    needs: [authorize, prepare]\n"):
            with self.subTest(replacement=replacement):
                release = self.release.replace(original, replacement, 1)
                self.assertNotEqual(release, self.release)
                with self.assertRaisesRegex(
                    ValueError, "publish must preserve its gate \\(needs\\)"
                ):
                    SYNC.synchronize(self.source, release)

    def test_publish_rejects_bypassed_condition(self):
        original = (
            "    if: github.event_name == 'workflow_dispatch' && inputs.publish == true && "
            "inputs.run_instrumented == true && needs.build.outputs.is_release == 'true'\n"
        )
        for replacement in (
            "    if: always()\n",
            "    if: github.event_name == 'workflow_dispatch' && inputs.publish == true && "
            "needs.build.outputs.is_release == 'true'\n",
            "    if: github.event_name == 'workflow_dispatch' && inputs.publish == false && "
            "inputs.run_instrumented == true && needs.build.outputs.is_release == 'true'\n",
        ):
            with self.subTest(replacement=replacement):
                release = self.release.replace(original, replacement, 1)
                self.assertNotEqual(release, self.release)
                with self.assertRaisesRegex(ValueError, "publish must preserve its gate \\(if\\)"):
                    SYNC.synchronize(self.source, release)

    def test_publish_rejects_wrong_environment(self):
        release = self.release.replace(
            "    environment: release\n", "    environment: android-anon-release\n", 1
        )
        self.assertNotEqual(release, self.release)
        with self.assertRaisesRegex(ValueError, "publish must preserve its gate \\(environment\\)"):
            SYNC.synchronize(self.source, release)

    def test_publish_rejects_additional_permissions(self):
        release = self.release.replace(
            "      contents: write # create/upload release assets; gated by owner job and environment\n",
            "      contents: write\n      pull-requests: write\n",
            1,
        )
        self.assertNotEqual(release, self.release)
        with self.assertRaisesRegex(ValueError, "publish permissions"):
            SYNC.synchronize(self.source, release)

    def test_publish_rejects_missing_or_drifted_tag_checks(self):
        cases = (
            (
                "      TAG: ${{ needs.build.outputs.tag }}",
                "      TAG: ${{ inputs.tag }}",
                "tag source",
            ),
            ('git show-ref --verify --quiet "refs/tags/${TAG}"', "true", "tag checks"),
            (
                'gh release create "$TAG" --verify-tag --draft --prerelease=false --latest=false',
                'gh release create "$TAG" --draft --prerelease=false --latest=false',
                "tag checks",
            ),
            (
                '[[ "$(gh api "repos/$GH_REPO/commits/refs/tags/$TAG" --jq .sha)" == "$GITHUB_SHA" ]]',
                "true",
                "tag checks",
            ),
            (
                '[[ "$TAG" == v2.5.2 && "$IS_PRERELEASE" == false ]]',
                '[[ "$TAG" == v2.5.2 ]]',
                "tag checks",
            ),
            (
                'git show-ref --verify --quiet "refs/tags/${TAG}"',
                '# git show-ref --verify --quiet "refs/tags/${TAG}"',
                "tag checks",
            ),
        )
        head, separator, publish = self.release.partition("\n  publish:\n")
        self.assertTrue(separator)
        for before, after, expected in cases:
            with self.subTest(before=before):
                mutated_publish = publish.replace(before, after, 1)
                self.assertNotEqual(mutated_publish, publish)
                release = head + separator + mutated_publish
                with self.assertRaisesRegex(ValueError, expected):
                    SYNC.synchronize(self.source, release)
