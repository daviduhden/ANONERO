#!/usr/bin/env python3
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

"""Synchronize release's embedded manual test suite without executing jobs.

The supported format is the repository's indentation-based workflow layout, not
arbitrary YAML. test.yml owns shared jobs from unit through the end of the file.
Both workflows check out the dispatched github.sha; release strips Gradle dependency
caches and appends the required-suite aggregate job.
"""

import argparse
import difflib
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
START = "  # BEGIN GENERATED TEST JOBS\n"
END = "  # END GENERATED TEST JOBS\n"
SOURCE_REF = "${{ github.sha }}"


DEFAULT_BRANCH_CACHE_READ_ONLY = (
    "${{ github.ref != format('refs/heads/{0}', github.event.repository.default_branch) }}"
)
JAVA_CACHE = re.compile(
    r"^          cache: gradle\n"
    r"          cache-path: ~/\.gradle/caches/modules-2\n"
    r"          cache-jdk: false\n"
    r"          cache-read-only: (?P<mode>true|\$\{\{ github\.ref != format\('refs/heads/\{0\}',"
    r" github\.event\.repository\.default_branch\) \}\})(?:[^\n]*)\n",
    re.MULTILINE,
)

SHARED_JOB_NAMES = (
    "unit",
    "lint",
    "jni-contract",
    "i18n",
    "native-language-policy",
    "native",
    "assemble",
    "instrumented",
)
RESERVED_JOB_NAMES = {
    "authorize",
    "test",
    "build",
    "sign-anon",
    "sign-nero",
    "prepare",
    "publish",
}
PUBLISH_CONDITION = (
    "github.event_name == 'workflow_dispatch' && inputs.publish == true && "
    "inputs.run_instrumented == true && needs.build.outputs.is_release == 'true'"
)
AUTHORIZE_CONDITION = (
    "github.actor == github.repository_owner && github.triggering_actor == github.repository_owner"
)


def job_map(text: str) -> dict[str, str]:
    return dict(
        re.findall(
            r"^  ([\w-]+):\n(.*?)(?=^  [\w-]+:|\Z)",
            text,
            re.MULTILINE | re.DOTALL,
        )
    )


def job_needs(job: str, label: str) -> list[str]:
    values = re.findall(r"^    needs: (.+)$", job, re.MULTILINE)
    if len(values) != 1:
        raise ValueError(f"{label}: expected exactly one needs entry")
    raw = values[0].strip()
    if raw.startswith("[") and raw.endswith("]"):
        items = [item.strip() for item in raw[1:-1].split(",") if item.strip()]
    else:
        items = [raw]
    if (
        not items
        or len(items) != len(set(items))
        or any(not re.fullmatch(r"[\w-]+", item) for item in items)
    ):
        raise ValueError(f"{label}: invalid needs entry")
    return items


def strip_comments(text: str) -> str:
    """Drop shell/YAML comments without mangling quoted literal text."""
    lines: list[str] = []
    for line in text.splitlines():
        result: list[str] = []
        quote: str | None = None
        escaped = False
        for index, char in enumerate(line):
            if escaped:
                result.append(char)
                escaped = False
                continue
            if quote is not None:
                result.append(char)
                if char == "\\" and quote == '"':
                    escaped = True
                elif char == quote:
                    quote = None
                continue
            if char in {"'", '"'}:
                quote = char
                result.append(char)
                continue
            if char == "#" and (index == 0 or line[index - 1].isspace()):
                break
            result.append(char)
        lines.append("".join(result))
    return "\n".join(lines)


def secret_references(text: str, label: str) -> list[str]:
    """Return explicit ``secrets.NAME`` references, rejecting dynamic access."""
    stripped = strip_comments(text)
    names: list[str] = []
    for match in re.finditer(r"\bsecrets\b", stripped):
        reference = re.match(
            r"\s*(?:\.\s*([A-Za-z_][A-Za-z0-9_]*)|\[\s*['\"]([^'\"]+)['\"]\s*\])",
            stripped[match.end() :],
        )
        if reference is None:
            raise ValueError(f"{label} must not access secrets dynamically")
        names.append(reference.group(1) or reference.group(2))
    return names


def require_no_secrets(text: str, label: str) -> None:
    if secret_references(text, label):
        raise ValueError(f"{label} must not access secrets")


def validate_java_cache(job: str, label: str, name: str) -> str:
    blocks = list(JAVA_CACHE.finditer(job))
    java_steps = job.count("uses: actions/setup-java@")
    if java_steps == 0 and not blocks:
        return job
    if not java_steps or len(blocks) != java_steps:
        raise ValueError(
            f"{label}: unsupported cache/ref format "
            f"(setup-java={java_steps}, cache blocks={len(blocks)})"
        )
    expected = "true" if name == "lint" else DEFAULT_BRANCH_CACHE_READ_ONLY
    for block in blocks:
        if block.group("mode") != expected:
            raise ValueError(f"{label}: unsupported cache/ref format (cache-read-only)")
    return JAVA_CACHE.sub("", job)


def job_if(job: str, label: str) -> str:
    lines = job.splitlines()
    for index, line in enumerate(lines):
        if not line.startswith("    if:"):
            continue
        value = line[len("    if:") :].strip()
        for continuation in lines[index + 1 :]:
            if continuation.strip() and not continuation.startswith("      "):
                break
            if continuation.strip():
                value += " " + continuation.strip()
        value = re.sub(r"^(?:[>|]-?)\s*", "", value)
        value = re.sub(r"\s+", " ", value).strip()
        return value
    raise ValueError(f"{label}: missing job-level if condition")


def job_permissions(job: str, label: str) -> dict[str, str]:
    lines = job.splitlines()
    for index, line in enumerate(lines):
        if line == "    permissions: {}":
            return {}
        if line == "    permissions:":
            permissions: dict[str, str] = {}
            for item in lines[index + 1 :]:
                if not item.startswith("      "):
                    break
                entry = re.sub(r"\s+#.*$", "", item.strip())
                if not entry:
                    continue
                if ":" not in entry:
                    raise ValueError(f"{label}: invalid permissions entry")
                key, value = (part.strip() for part in entry.split(":", 1))
                if not key or not value or key in permissions:
                    raise ValueError(f"{label}: invalid permissions entry")
                permissions[key] = value
            return permissions
    raise ValueError(f"{label}: missing permissions block")


def validate_shared_job_policy(jobs_text: str, names: list[str]) -> None:
    blocks = job_map(jobs_text)
    for name in names:
        job = blocks.get(name)
        if job is None:
            raise ValueError(f"test.yml: missing body for shared job {name}")
        label = f"test.yml: {name}"
        needs = job_needs(job, label)
        if "authorize" not in needs:
            raise ValueError(f"{label} must depend on authorize")
        unknown = set(needs) - {"authorize", *names}
        if unknown or name in needs:
            raise ValueError(f"{label} has invalid job dependencies")
        if job_permissions(job, label) != {"contents": "read"}:
            raise ValueError(f"{label} must use read-only permissions")
        require_no_secrets(job, label)
        remaining = validate_java_cache(job, label, name)
        if (
            re.search(
                r"^ +cache[\w-]*:",
                remaining.replace("          cache-disabled: true\n", ""),
                re.MULTILINE,
            )
            or remaining.count("          cache-disabled: true\n")
            != remaining.count("uses: gradle/actions/setup-gradle@")
            or "uses: actions/cache@" in remaining
            or "uses: actions/cache/" in remaining
        ):
            raise ValueError(f"{label}: unsupported cache/ref format")


def require_manual_dispatch(text: str, name: str) -> None:
    match = re.search(r"^on:\n(.*?)(?=^[^\s#])", text, re.MULTILINE | re.DOTALL)
    if match is None or re.findall(r"^  ([\w-]+):", match[1], re.MULTILINE) != [
        "workflow_dispatch"
    ]:
        raise ValueError(f"{name}: only workflow_dispatch is permitted")


def shared_jobs(source: str) -> tuple[str, list[str]]:
    # Unit is the boundary between Tests-specific authorization and the shared jobs.
    if source.count("\n  unit:\n") != 1:
        raise ValueError("test.yml: expected one unit job starting the shared suite")
    jobs = "  unit:\n" + source.split("\n  unit:\n", 1)[1]
    names = re.findall(r"^  ([\w-]+):$", jobs, re.MULTILINE)
    if (
        tuple(names) != SHARED_JOB_NAMES
        or len(names) != len(set(names))
        or RESERVED_JOB_NAMES.intersection(names)
    ):
        raise ValueError(
            "test.yml: missing, duplicate or reserved shared job names; "
            "must match the reviewed allowlist"
        )
    validate_shared_job_policy(jobs, names)
    return jobs.rstrip() + "\n", names


def aggregate_job(names: list[str]) -> str:
    return """
  test:
    name: Required test suite
    needs: [authorize, @NEEDS@]
    # Run the aggregate even if a required job failed or was skipped; reject it below.
    if: ${{ always() && needs.authorize.result == 'success' }}
    runs-on: ubuntu-latest
    timeout-minutes: 5
    permissions: {}
    outputs:
      native_artifact: ${{ needs.native.outputs.artifact }}
    steps:
      - name: Require all tests and the native artifact from this run
        shell: bash
        env:
          JOB_RESULTS: ${{ toJSON(needs) }}
          RUN_INSTRUMENTED: ${{ inputs.run_instrumented }}
        run: |
          set -euo pipefail
          python3 - <<'PY'
          import json
          import os

          jobs = json.loads(os.environ["JOB_RESULTS"])
          required = @NAMES@
          run_instrumented = os.environ["RUN_INSTRUMENTED"] == "true"
          for name in required:
              expected = "success"
              if name == "instrumented" and not run_instrumented:
                  expected = "skipped"
              actual = jobs.get(name, {}).get("result")
              if actual != expected:
                  raise SystemExit(f"Required job {name}: expected {expected}, got {actual}")
          artifact = jobs.get("native", {}).get("outputs", {}).get("artifact", "")
          if not artifact:
              raise SystemExit("Required native artifact output is missing")
          print("Required test suite passed in this workflow execution")
          PY
""".replace("@NEEDS@", ", ".join(names)).replace("@NAMES@", repr(["authorize", *names]))


def generated_block(source: str) -> str:
    jobs, names = shared_jobs(source)
    checkouts = len(re.findall(r"^        uses: actions/checkout@", jobs, re.MULTILINE))
    refs = jobs.count(f"          ref: {SOURCE_REF}\n")
    if not checkouts or refs != checkouts:
        raise ValueError(
            "Unsupported shared job cache/ref format "
            f"(checkouts={checkouts}, dispatched refs={refs})"
        )
    # Shared checkouts already use the dispatched commit; avoid artifacts from a
    # Gradle cache populated outside the release run.
    java_steps = jobs.count("uses: actions/setup-java@")
    blocks = list(JAVA_CACHE.finditer(jobs))
    if not java_steps or len(blocks) != java_steps:
        raise ValueError(
            "Unsupported shared job cache/ref format "
            f"(setup-java={java_steps}, cache blocks={len(blocks)})"
        )
    jobs = JAVA_CACHE.sub("", jobs)
    if (
        re.search(
            r"^ +cache[\w-]*:", jobs.replace("          cache-disabled: true\n", ""), re.MULTILINE
        )
        or jobs.count("          cache-disabled: true\n")
        != jobs.count("uses: gradle/actions/setup-gradle@")
        or "uses: actions/cache@" in jobs
    ):
        raise ValueError("Unsupported shared job cache/ref format (unexpected cache directive)")
    return START + jobs + aggregate_job(names) + END


def check_env(source: str, release: str) -> None:
    pattern = r"^  ((?:ANDROID_\w+|GRADLE_OPTS)): (.+)$"
    source_env = dict(re.findall(pattern, source.split("\njobs:\n", 1)[0], re.MULTILINE))
    release_env = dict(re.findall(pattern, release.split("\njobs:\n", 1)[0], re.MULTILINE))
    if not source_env or source_env != release_env:
        raise ValueError("Shared test/release workflow environment values differ")


def require_pre_suite_jobs(text: str, label: str) -> None:
    if "\njobs:\n" not in text:
        raise ValueError(f"{label}: missing jobs block")
    jobs_text = text.split("\njobs:\n", 1)[1]
    prefix = jobs_text.split("\n  unit:\n", 1)[0]
    names = set(job_map(prefix))
    if names != {"authorize"}:
        raise ValueError(f"{label}: unexpected or missing pre-suite jobs: {sorted(names)}")


def require_authorize_gate(text: str, label: str) -> None:
    jobs = job_map(text)
    authorize = jobs.get("authorize")
    if not authorize:
        raise ValueError(f"{label}: authorize job is missing")
    if re.search(r"^    needs:", authorize, re.MULTILINE):
        raise ValueError(f"{label}: authorize must not depend on another job")
    if job_permissions(authorize, f"{label}: authorize") != {}:
        raise ValueError(f"{label}: authorize must use empty permissions")
    if job_if(authorize, f"{label}: authorize") != AUTHORIZE_CONDITION:
        raise ValueError(f"{label}: authorize must preserve the owner condition")
    require_no_secrets(authorize, f"{label}: authorize")


def require_signing_gate(release_tail: str) -> None:
    jobs = job_map(release_tail)
    for flavor in ("anon", "nero"):
        name = f"sign-{flavor}"
        label = f"release.yml: {name}"
        job = jobs.get(name, "")
        expected = {
            "needs": "[authorize, build, instrumented]",
            "if": "inputs.run_instrumented == true && needs.instrumented.result == 'success'",
            "environment": f"android-{flavor}-release",
        }
        for field, value in expected.items():
            if re.findall(rf"^    {field}: (.+)$", job, re.MULTILINE) != [value]:
                raise ValueError(f"{label} must preserve its signing gate ({field})")
        if job_permissions(job, label) != {}:
            raise ValueError(f"{label} must use empty permissions")
        stripped = strip_comments(job)
        if "actions/checkout@" in stripped:
            raise ValueError(f"{label} must not check out project source")
        if re.search(r"(?:^|\s)(?:\./)?gradlew\b|gradle/actions/", stripped, re.MULTILINE):
            raise ValueError(f"{label} must not run project Gradle code")
        prefix = flavor.upper()
        allowed = {
            f"{prefix}_KEYSTORE_BASE64",
            f"{prefix}_KEYSTORE_PASSWORD",
            f"{prefix}_KEY_PASSWORD",
        }
        if sorted(secret_references(job, label)) != sorted(allowed):
            raise ValueError(f"{label} must reference only its reviewed signing secrets")


def require_release_gates(release_tail: str) -> None:
    jobs = job_map(release_tail)
    allowed_jobs = {"build", "sign-anon", "sign-nero", "prepare", "publish"}
    if set(jobs) != allowed_jobs:
        raise ValueError(
            "release.yml: unexpected or missing release jobs: "
            f"expected={sorted(allowed_jobs)}, actual={sorted(jobs)}"
        )
    require_signing_gate(release_tail)
    build = jobs.get("build")
    if not build:
        raise ValueError("release.yml: build job is missing")
    if re.findall(r"^    needs: (.+)$", build, re.MULTILINE) != ["[authorize, test]"]:
        raise ValueError("release.yml: build must preserve its gate (needs)")
    if job_permissions(build, "release.yml: build") != {"contents": "read"}:
        raise ValueError("release.yml: build must use read-only permissions")
    require_no_secrets(build, "release.yml: build")

    prepare = jobs.get("prepare")
    if not prepare:
        raise ValueError("release.yml: prepare job is missing")
    if job_needs(prepare, "release.yml: prepare") != [
        "authorize",
        "build",
        "sign-anon",
        "sign-nero",
    ]:
        raise ValueError("release.yml: prepare must preserve its gate (needs)")
    if job_permissions(prepare, "release.yml: prepare") != {}:
        raise ValueError("release.yml: prepare must use empty permissions")
    if re.search(r"^    if:", strip_comments(prepare), re.MULTILINE):
        raise ValueError("release.yml: prepare must not override its default success gate")
    require_no_secrets(prepare, "release.yml: prepare")

    publish = jobs.get("publish")
    if not publish:
        raise ValueError("release.yml: publish job is missing")
    expected = {
        "needs": "[authorize, build, prepare]",
        "if": PUBLISH_CONDITION,
        "environment": "release",
    }
    for field, value in expected.items():
        if re.findall(rf"^    {field}: (.+)$", publish, re.MULTILINE) != [value]:
            raise ValueError(f"release.yml: publish must preserve its gate ({field})")
    if job_permissions(publish, "release.yml: publish") != {"contents": "write"}:
        raise ValueError("release.yml: publish permissions must remain limited to contents: write")
    publish_code = strip_comments(publish)
    for tag_source in (
        "      TAG: ${{ needs.build.outputs.tag }}",
        "      IS_PRERELEASE: ${{ needs.build.outputs.is_prerelease }}",
    ):
        if tag_source not in publish_code:
            raise ValueError("release.yml: publish must preserve its tag source")
    tag_checks = (
        ('git show-ref --verify --quiet "refs/tags/${TAG}"', "tag existence"),
        ('[[ "$(git cat-file -t "refs/tags/${TAG}")" == tag ]]', "annotated tag"),
        ('"$TAG_COMMIT" != "$SOURCE_SHA"', "tag commit"),
        ('"$SOURCE_SHA" != "$GITHUB_SHA"', "dispatch commit"),
        ('"$(git rev-parse HEAD)" != "$SOURCE_SHA"', "checkout commit"),
        (
            'gh release create "$TAG" --verify-tag --draft --prerelease=false --latest=false',
            "verified draft creation",
        ),
        (
            '[[ "$(gh api "repos/$GH_REPO/commits/refs/tags/$TAG" --jq .sha)" == "$GITHUB_SHA" ]]',
            "remote tag SHA",
        ),
    )
    for check, description in tag_checks:
        if check not in publish_code:
            raise ValueError(f"release.yml: publish must preserve tag checks ({description})")
    if not re.search(
        r'\[\[ "\$TAG" == v[0-9]+\.[0-9]+\.[0-9]+ && "\$IS_PRERELEASE" == false \]\]',
        publish_code,
    ):
        raise ValueError(
            "release.yml: publish must preserve tag checks (release tag and prerelease flag)"
        )


def synchronize(source: str, release: str) -> str:
    require_manual_dispatch(source, "test.yml")
    require_manual_dispatch(release, "release.yml")
    require_pre_suite_jobs(source, "test.yml")
    require_authorize_gate(source, "test.yml")
    check_env(source, release)
    if release.count(START) != 1 or release.count(END) != 1:
        raise ValueError("release.yml: expected exactly one generated block")
    before, remaining = release.split(START, 1)
    _, after = remaining.split(END, 1)
    require_pre_suite_jobs(before, "release.yml")
    require_authorize_gate(before, "release.yml")
    require_release_gates(after)
    return before + generated_block(source) + after


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="fail on drift, without writing")
    mode.add_argument("--write", action="store_true", help="regenerate only the release job block")
    args = parser.parse_args()
    source_path = ROOT / ".github/workflows/test.yml"
    release_path = ROOT / ".github/workflows/release.yml"
    source = source_path.read_text(encoding="utf-8")
    release = release_path.read_text(encoding="utf-8")
    try:
        updated = synchronize(source, release)
    except ValueError as error:
        parser.error(str(error))
    if args.write:
        release_path.write_text(updated, encoding="utf-8")
        print("Regenerated embedded release test jobs (no workflow executed)")
    elif updated != release:
        print(
            "".join(
                difflib.unified_diff(
                    release.splitlines(keepends=True),
                    updated.splitlines(keepends=True),
                    fromfile=str(release_path),
                    tofile="expected generated jobs",
                )
            )
        )
        return 1
    else:
        print("Manual workflow shared jobs are synchronized (static check only)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
