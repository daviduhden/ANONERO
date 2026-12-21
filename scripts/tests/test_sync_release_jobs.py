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

    def test_stable_release_uses_the_exact_main_tag_and_version(self):
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('versionName = "2.2.0"', gradle)
        self.assertRegex(gradle, r"(?m)^\s*versionCode = 10$")
        gate = self.release.split("  authorize:", 1)[1].split("  # BEGIN GENERATED TEST JOBS", 1)[0]
        self.assertIn('"$GITHUB_REF" != refs/heads/main', gate)
        self.assertIn('"$REQUESTED_TAG" != v2.2.0', gate)
        self.assertIn(
            '"$TAG" != "v$VERSION" || "$VERSION" != "2.2.0" || "$VERSION_CODE" != 10', self.release
        )
        self.assertIn(
            '"$HEAD_COMMIT" != "$TAG_COMMIT" ]] || [[ "$HEAD_COMMIT" != "$DISPATCH_SHA"',
            self.release,
        )
        self.assertEqual(self.release.count('git cat-file -t "refs/tags/${TAG}"'), 2)
        self.assertEqual(self.release.count('"$target_sdk" == 37'), 2)
        self.assertIn("--draft --prerelease=false --latest=false", self.release)
        self.assertIn(
            '.draft == true and .prerelease == false and .tag_name == "v2.2.0"', self.release
        )
        self.assertIn('.name == "ANONERO 2.2.0"', self.release)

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
            ("anonero-signed", "prepare"),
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
        release = self.release.replace("    name: JNI symbol contract", "    name: Drifted JNI job")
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
