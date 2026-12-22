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

"""Exercise the CI wrapper with a Gradle stub. No build is executed."""

import os
import subprocess
import tempfile
import unittest
from pathlib import Path

WRAPPER = Path(__file__).resolve().parents[2] / ".github/scripts/run-gradle-ci.sh"
THROTTLED = """A problem occurred configuring root project 'anonero'.
> Could not resolve all artifacts for configuration 'classpath'.
> Could not GET 'https://repo.maven.apache.org/maven2/example.pom'.
  > Received status code 429 from server: Too Many Requests
"""


class GradleCiRetryTest(unittest.TestCase):
    def invoke(self, log, second_exit=0, first_exit=1):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            stub = root / "gradlew"
            stub.write_text(
                "#!/bin/sh\n"
                'if [ -e attempted ]; then exit "$SECOND_EXIT"; fi\n'
                "touch attempted\n"
                "printf '%s' \"$FIRST_LOG\"\n"
                'exit "$FIRST_EXIT"\n'
            )
            stub.chmod(0o700)
            pause = root / "sleep"
            pause.write_text("#!/bin/sh\nprintf '%s' \"$1\" >> pause\n")
            pause.chmod(0o700)
            result = subprocess.run(
                ["bash", str(WRAPPER), ":app:testAnonDebugUnitTest"],
                cwd=root,
                env={
                    **os.environ,
                    "PATH": f"{root}{os.pathsep}{os.environ['PATH']}",
                    "FIRST_LOG": log,
                    "FIRST_EXIT": str(first_exit),
                    "SECOND_EXIT": str(second_exit),
                },
                capture_output=True,
                text=True,
                timeout=10,
                check=False,
            )
            waited = (root / "pause").read_text() if (root / "pause").exists() else ""
            return result, waited

    def test_retries_rate_limited_classpath_before_tasks(self):
        result, waited = self.invoke(THROTTLED)
        self.assertEqual(result.returncode, 0)
        self.assertIn(int(waited), range(120, 181))
        self.assertIn(f"Retrying once in {waited} seconds.", result.stdout)
        self.assertIn(THROTTLED, result.stdout)

    def test_preserves_failure_of_the_retry(self):
        result, waited = self.invoke(THROTTLED, second_exit=19)
        self.assertEqual(result.returncode, 19)
        self.assertIn(int(waited), range(120, 181))

    def test_stacktrace_does_not_replace_the_primary_error(self):
        trace = (
            "Caused by: HttpRequestException: Could not GET "
            "'https://repo.maven.apache.org/maven2/example.pom'.\n"
            "    at some.frame\n"
            "Caused by: HttpErrorStatusCodeException: Received status code 429 from server:\n"
        )
        result, waited = self.invoke(THROTTLED.replace("GET", "HEAD") + trace)
        self.assertEqual(result.returncode, 0)
        self.assertIn(int(waited), range(120, 181))

    def test_lint_compile_classpath_throttle_before_tasks_is_retried(self):
        lint = """FAILURE: Build failed with an exception.

* What went wrong:
> Could not resolve all files for configuration ':app:anonDebugAndroidTestCompileClasspath'.
   > Could not resolve org.hamcrest:hamcrest-library:1.3.
      > Could not GET 'https://repo.maven.apache.org/maven2/org/hamcrest/hamcrest-library/1.3/hamcrest-library-1.3.pom'.
         > Received status code 429 from server: Too Many Requests
"""
        result, waited = self.invoke(lint)
        self.assertEqual(result.returncode, 0)
        self.assertIn(int(waited), range(120, 181))

    def test_interruption_never_restarts_gradle(self):
        result, waited = self.invoke(THROTTLED, first_exit=143)
        self.assertEqual(result.returncode, 143)
        self.assertEqual(waited, "")

    def test_does_not_retry_unrelated_failures(self):
        for log in (
            THROTTLED.replace("429", "404"),
            THROTTLED.replace("repo.maven.apache.org", "other.example"),
            THROTTLED.replace(
                "Could not resolve all artifacts for configuration 'classpath'.",
                "Other configuration error.",
            ),
            THROTTLED + THROTTLED.replace("429", "403"),
            THROTTLED + THROTTLED.replace("repo.maven.apache.org", "other.example"),
            THROTTLED.replace("https://", "https://other.example/https://"),
            THROTTLED + "Script compilation error:\n  Line 3: unexpected token\n",
            THROTTLED + "e: file:///tmp/build.gradle.kts:3:1 Unresolved reference\n",
            "FAILURE: Build completed with 2 failures.\n" + THROTTLED,
            "   > Task :app:compileAnonDebugKotlin\n" + THROTTLED,
            "> Task :app:testAnonDebugUnitTest FAILED\n" + THROTTLED,
            "> Task :app:compileAnonDebugKotlin FAILED\ne: compilation error\n",
        ):
            with self.subTest(log=log):
                result, waited = self.invoke(log)
                self.assertEqual(result.returncode, 1)
                self.assertEqual(waited, "")
