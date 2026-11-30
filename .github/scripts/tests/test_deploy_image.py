"""Keep the shared latest image connected across CI publication and server pull."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[3]
IMAGE = "ghcr.io/kusitms-34th-bunch/bunch_server:latest"


class LatestImageTest(unittest.TestCase):
    def step(self, name):
        workflow = (ROOT / '.github/workflows/ci.yml').read_text()
        return workflow.split(f'      - name: {name}\n', 1)[1].split('\n      - name:', 1)[0]

    def test_publish_keeps_build_push_action_and_common_latest(self):
        step = self.step('Build and push image')
        self.assertIn('uses: docker/build-push-action@v6', step)
        self.assertIn('push: true', step)
        self.assertIn('tags: ' + IMAGE, step)
        self.assertNotIn('tags: ghcr.io/kusitms-34th-bunch/bunch_server:${{ github.sha }}', step)

    def test_failed_or_skipped_publish_does_not_trigger_server_pull(self):
        step = self.step('Pull published image on server')
        self.assertIn("if: steps.publish.outcome == 'success'", step)
        self.assertNotIn('outputs.digest', step)

    def test_server_pull_uses_same_latest_without_digest_lookup(self):
        step = self.step('Pull published image on server')
        self.assertIn('APP_IMAGE: ' + IMAGE, step)
        self.assertIn("docker pull '$APP_IMAGE'", step)
        self.assertNotIn('docker image inspect', step)


if __name__ == '__main__':
    unittest.main()
