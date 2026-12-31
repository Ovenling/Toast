"""Offline regression tests for GitHub release visibility delays."""

import importlib.util
from pathlib import Path
import subprocess
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / "publish-release.py"
spec = importlib.util.spec_from_file_location("publisher", SCRIPT)
publisher = importlib.util.module_from_spec(spec)
spec.loader.exec_module(publisher)


class ReleaseRetries(unittest.TestCase):
    @patch.object(publisher.time, "sleep")
    def test_delayed_draft(self, sleep):
        draft = {"id": 42, "draft": True}
        with patch.object(publisher, "find_release", side_effect=[None, None, draft]):
            self.assertEqual(publisher.wait_for_draft("owner/app", "v1.0.0"), draft)
        self.assertEqual(sleep.call_count, 2)

    @patch.object(publisher.time, "sleep")
    @patch.object(publisher.subprocess, "run")
    def test_delayed_attestation(self, run, sleep):
        missing = subprocess.CalledProcessError(
            1, "gh", stderr="no attestations for tag v1.0.0 (sha1:abc)"
        )
        run.side_effect = [missing, subprocess.CompletedProcess("gh", 0, stderr="")]
        publisher.verify_attestation("owner/app", "v1.0.0")
        self.assertEqual(run.call_count, 2)
        sleep.assert_called_once()

    @patch.object(publisher.time, "sleep")
    @patch.object(publisher.subprocess, "run")
    def test_verification_failure_is_terminal(self, run, sleep):
        run.side_effect = subprocess.CalledProcessError(1, "gh", stderr="invalid signature")
        with self.assertRaisesRegex(SystemExit, "invalid signature"):
            publisher.verify_attestation("owner/app", "v1.0.0")
        run.assert_called_once()
        sleep.assert_not_called()

    @patch.object(publisher.time, "sleep")
    def test_draft_timeout(self, sleep):
        with patch.object(publisher, "find_release", return_value=None):
            with self.assertRaisesRegex(SystemExit, "draft release"):
                publisher.wait_for_draft("owner/app", "v1.0.0")
        self.assertEqual(sum(call.args[0] for call in sleep.call_args_list), 120)


if __name__ == "__main__":
    unittest.main()
