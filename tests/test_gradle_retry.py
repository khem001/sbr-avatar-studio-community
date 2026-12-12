import contextlib
import importlib.util
import io
import pathlib
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location(
    "gradle_retry", pathlib.Path(__file__).resolve().parents[1] / "tools" / "gradle_retry.py")
retry = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(retry)


class GradleRetryTest(unittest.TestCase):
    def test_retries_only_transient_and_preserves_arguments(self):
        calls, sleeps = [], []
        outcomes = iter([(1, True), (1, True), (0, False)])
        def invoke(args):
            calls.append(tuple(args))
            return next(outcomes)
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(retry.run(["--no-daemon", ":app:lintDebug"], invoke, sleeps.append), 0)
        self.assertEqual(calls, [("--no-daemon", ":app:lintDebug")] * 3)
        self.assertEqual(sleeps, [15, 45])

    def test_permanent_error_is_not_retried(self):
        calls = []
        self.assertEqual(retry.run([":app:lintDebug"], lambda a: (7, False),
                                   calls.append), 7)
        self.assertEqual(calls, [])

    def test_retry_is_bounded(self):
        waits = []
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(retry.run([":app:lintDebug"], lambda a: (9, True),
                                       waits.append), 9)
        self.assertEqual(waits, [15, 45])

    def test_actual_log_classification(self):
        for log, expected in [
            ("Could not resolve dependency\nReceived status code 429 from server: Too Many Requests\n", True),
            ("Could not GET resource\nReceived status code 503 from server\n", False),
            ("error: cannot find symbol\nCould not resolve dependency\nReceived status code 429 from server\n", False),
            ("HTTP 429\n", False),
        ]:
            class Process:
                stdout = io.StringIO(log)
                def __enter__(self): return self
                def __exit__(self, *args): pass
                def wait(self): return 1
            with patch.object(retry.subprocess, "Popen", return_value=Process()), contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(retry.attempt([":app:lintDebug"]), (1, expected))


if __name__ == "__main__":
    unittest.main()
