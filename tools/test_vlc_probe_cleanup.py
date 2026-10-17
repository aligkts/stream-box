import importlib.util
from pathlib import Path
from types import SimpleNamespace
import unittest

spec = importlib.util.spec_from_file_location("runner_cleanup", Path(__file__).with_name("vlc_probe_cleanup.py"))
cleanup_module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cleanup_module)

class CleanupTest(unittest.TestCase):
    def run_cleanup(self, outcome):
        events = []
        def sim(*args, **kwargs):
            events.append("terminate")
            if isinstance(outcome, Exception): raise outcome
            return SimpleNamespace(returncode=outcome)
        gate = SimpleNamespace(set=lambda: events.append("unblock"))
        server = SimpleNamespace(shutdown=lambda: events.append("shutdown"), server_close=lambda: events.append("close"))
        try:
            cleanup_module.cleanup_probe(sim, "device", "bundle", True, gate, server)
        except Exception as error:
            return events, error
        return events, None

    def test_success_requires_termination_and_server_cleanup(self):
        events, error = self.run_cleanup(0)
        self.assertIsNone(error)
        self.assertEqual(["terminate", "unblock", "shutdown", "close"], events)

    def test_nonzero_termination_fails_after_cleaning_server(self):
        events, error = self.run_cleanup(1)
        self.assertIsInstance(error, RuntimeError)
        self.assertEqual(["terminate", "unblock", "shutdown", "close"], events)

    def test_termination_exception_still_cleans_server(self):
        events, error = self.run_cleanup(TimeoutError("termination timeout"))
        self.assertIsInstance(error, TimeoutError)
        self.assertEqual(["terminate", "unblock", "shutdown", "close"], events)

if __name__ == "__main__": unittest.main()
