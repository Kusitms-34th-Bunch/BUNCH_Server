import importlib.util
from pathlib import Path
import sys
import tempfile
import subprocess
import unittest

sys.path.insert(0, str(Path(__file__).parent))
SPEC = importlib.util.spec_from_file_location("loadtest_measure", Path(__file__).with_name("measure.py"))
measure = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(measure)


class MeasurementPlanTest(unittest.TestCase):
    def test_missing_or_failed_telemetry_cannot_pass(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "observations.jsonl"
            path.write_text('{"prometheus":["metric 1"],"docker":[{},{}],"errors":[]}\n')
            self.assertTrue(measure.observation_status(path, {}, {})["complete"])
            self.assertFalse(measure.observation_status(path, {"collection_error": "timeout"}, {})["complete"])
            path.write_text('{"prometheus":[],"docker":[],"errors":["timeout"]}\n')
            self.assertFalse(measure.observation_status(path, {}, {})["complete"])
            path.write_text("")
            self.assertFalse(measure.observation_status(path, {}, {})["complete"])

    def test_process_group_is_terminated_and_reaped(self):
        process = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(60)"], start_new_session=True)
        try:
            measure.stop_process(process)
            self.assertIsNotNone(process.poll())
        finally:
            if process.poll() is None:
                process.kill()
                process.wait(timeout=5)

    def test_full_suite_has_isolated_stages(self):
        stages = list(measure.stages("all", [5, 10, 20], "120s"))
        self.assertEqual(len(stages), 17)
        self.assertEqual([stage[0] for stage in stages[:3]], ["smoke", "warmup", "bunches-5"])
        self.assertEqual([stage[0] for stage in stages[-3:]], ["flow-5", "flow-10", "flow-20"])
        self.assertTrue(all(stage[3] == "120s" for stage in stages[2:]))

    def test_exploration_is_explicit(self):
        self.assertFalse(any(stage[0].startswith("mixed") for stage in measure.stages("all", [5], "120s")))
        self.assertEqual([stage[0] for stage in measure.stages("explore", [5], "120s")],
                         ["mixed-40", "mixed-80"])

    def test_invalid_configuration_rejected(self):
        for value in ("0s", "forever", "3601s", "-1s", "1h"):
            with self.subTest(duration=value), self.assertRaises(measure.argparse.ArgumentTypeError):
                measure.duration(value)
        for value in ("0", "5,5", "5,1001", "5,-1", "1.5"):
            with self.subTest(rates=value), self.assertRaises(measure.argparse.ArgumentTypeError):
                measure.rates(value)


if __name__ == "__main__":
    unittest.main()
