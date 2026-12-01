"""Exercise the CI-to-server deployment handoff without network or credentials."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[3]
IMAGE = "ghcr.io/kusitms-34th-bunch/bunch_server:latest"
SCRIPT = ROOT / '.github/scripts/deploy_blue_green.sh'


class LatestImageTest(unittest.TestCase):
    def step(self, name):
        workflow = (ROOT / '.github/workflows/ci.yml').read_text()
        return workflow.split(f'      - name: {name}\n', 1)[1].split('\n      - name:', 1)[0]

    def test_publish_keeps_build_push_action_and_main_only_common_latest(self):
        step = self.step('Build and push image')
        self.assertIn('uses: docker/build-push-action@v6', step)
        self.assertIn('push: true', step)
        self.assertIn('tags: ' + IMAGE, step)
        self.assertIn("github.event_name == 'push'", step)
        self.assertIn("github.ref == 'refs/heads/main'", step)
        self.assertIn("needs.changes.outputs.app == 'true'", step)
        self.assertNotIn('tags: ghcr.io/kusitms-34th-bunch/bunch_server:${{ github.sha }}', step)

    def test_failed_or_skipped_publish_does_not_trigger_server_deployment(self):
        step = self.step('Pull published image on server')
        self.assertIn("if: steps.publish.outcome == 'success'", step)
        self.assertNotIn('outputs.digest', step)

    def test_server_deployment_uses_same_latest_and_tested_script(self):
        step = self.step('Pull published image on server')
        self.assertIn('APP_IMAGE: ' + IMAGE, step)
        self.assertIn('bash .github/scripts/deploy_blue_green.sh', step)
        self.assertIn("docker pull '$APP_IMAGE'", SCRIPT.read_text())
        self.assertNotIn('docker image inspect', SCRIPT.read_text())


# Use the real interpreter directly, including for the python3 fake. Git archives
# an actual temporary commit; SSH runs the unmodified remote body in a fake HOME.
FAKE_COMMAND = r'''
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile

name = Path(sys.argv[0]).name
args = sys.argv[1:]
home = Path(os.environ['REMOTE_HOME'])
failure = os.environ.get('FAIL_STAGE', '')

def record(event, **details):
    with open(os.environ['EVENT_LOG'], 'a') as stream:
        stream.write(json.dumps({'event': event, **details}) + '\n')

if name == 'git':
    assert args[:1] == ['archive'], args
    os.execv(os.environ['REAL_GIT'],
             [os.environ['REAL_GIT'], '-C', os.environ['FIXTURE_REPO'], *args])
elif name == 'sshpass':
    assert args[:2] == ['-d', '3'], args
    assert os.read(3, 4096).strip() == b'fixture-ssh-password'
    assert args[2] in ('ssh', 'scp'), args
    os.execvp(args[2], args[2:])
elif name == 'scp':
    record('upload')
    if failure == 'upload':
        sys.exit(31)
    source, destination = args[-2:]
    assert destination.startswith('fixture@fixture.invalid:'), destination
    with tarfile.open(source) as archive:
        members = archive.getnames()
        assert members and all(member.name.startswith('deploy/blue-green')
                               or (member.name == 'deploy' and member.isdir())
                               for member in archive.getmembers()), members
        assert not any(Path(p).name == '.env' or '.blue-green' in Path(p).parts
                       for p in members), members
    shutil.copyfile(source, home / destination.split(':', 1)[1])
elif name == 'ssh':
    assert args[-2] == 'fixture@fixture.invalid', args
    record('ssh')
    env = dict(os.environ, HOME=str(home))
    result = subprocess.run([os.environ['REAL_BASH'], '-c', args[-1]], env=env)
    sys.exit(result.returncode)
elif name == 'docker':
    config = Path(os.environ['DOCKER_CONFIG'])
    assert config.is_dir(), config
    if args[:1] == ['login']:
        assert args == ['login', 'ghcr.io', '-u', 'fixture-bot', '--password-stdin'], args
        assert sys.stdin.read() == 'fixture-ghcr-token'
        record('login', config=str(config))
        if failure == 'login':
            sys.exit(32)
        (config / 'config.json').write_text('fixture authenticated session')
    elif args[:1] == ['pull']:
        assert args == ['pull', os.environ['APP_IMAGE']], args
        assert (config / 'config.json').read_text() == 'fixture authenticated session'
        record('pull', config=str(config))
        if failure == 'pull':
            sys.exit(33)
    else:
        raise AssertionError('Unexpected app operation: ' + repr(args))
elif name == 'python3':
    release = home / 'bunch-deploy/releases' / os.environ['GITHUB_SHA']
    assert args == [str(release / 'deploy/blue-green/deploy.py'),
                    'deploy', '--directory', str(home / 'prod')], args
    assert Path(args[0]).read_text() == 'committed deployment script\n'
    assert (release / 'deploy/blue-green/nginx.conf').read_text() == 'committed nginx\n'
    assert not list(release.rglob('.env'))
    config = Path(os.environ['DOCKER_CONFIG'])
    assert (config / 'config.json').read_text() == 'fixture authenticated session'
    record('deploy', config=str(config), argv=args)
    if failure == 'deploy':
        sys.exit(34)
else:
    raise AssertionError('Unexpected fake command: ' + name)
'''


class DeploymentHandoffTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix='bunch-ci-deploy-')
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)
        self.remote = self.directory / 'remote'
        self.prod = self.remote / 'prod'
        (self.prod / '.blue-green').mkdir(parents=True)
        (self.prod / 'compose.yaml').write_text('existing server compose\n')
        (self.prod / '.env').write_text('EXISTING_SERVER_SETTING=preserve-me\n')
        (self.prod / '.blue-green/active.conf').write_text('existing active app\n')
        (self.prod / '.blue-green/tunnel-ready').write_text('routing verified\n')
        self.original_server_files = self.server_files()
        self.tmp = self.directory / 'tmp'
        self.tmp.mkdir()
        self.log = self.directory / 'events.jsonl'

        self.repo = self.directory / 'repo'
        assets = self.repo / 'deploy/blue-green'
        assets.mkdir(parents=True)
        (assets / 'deploy.py').write_text('committed deployment script\n')
        (assets / 'nginx.conf').write_text('committed nginx\n')
        (self.repo / '.env').write_text('DO_NOT_ARCHIVE=fixture\n')
        (self.repo / 'deploy/.env').write_text('DO_NOT_ARCHIVE=fixture\n')
        real_git = shutil.which('git')
        self.git(real_git, 'init', '--quiet')
        self.git(real_git, 'add', '--force', '.')
        self.git(real_git, '-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid',
                 '-c', 'core.hooksPath=/dev/null', 'commit', '--quiet', '-m', 'Fixture assets')
        sha = self.git(real_git, 'rev-parse', 'HEAD').strip()
        # Both HEAD and the working tree differ from the published commit, so
        # accidentally archiving either instead of GITHUB_SHA is observable.
        (assets / 'deploy.py').write_text('newer committed wrong script\n')
        (assets / 'nginx.conf').write_text('newer committed wrong nginx\n')
        self.git(real_git, 'add', '.')
        self.git(real_git, '-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid',
                 '-c', 'core.hooksPath=/dev/null', 'commit', '--quiet', '-m', 'Newer assets')
        (assets / 'deploy.py').write_text('uncommitted wrong script\n')
        (assets / 'nginx.conf').write_text('uncommitted wrong nginx\n')

        commands = self.directory / 'bin'
        commands.mkdir()
        for name in ('git', 'sshpass', 'scp', 'ssh', 'docker', 'python3'):
            command = commands / name
            command.write_text(f'#!{sys.executable}\n' + textwrap.dedent(FAKE_COMMAND))
            command.chmod(0o755)
        self.env = dict(os.environ, PATH=str(commands) + os.pathsep + os.defpath,
                        TMPDIR=str(self.tmp), REMOTE_HOME=str(self.remote),
                        EVENT_LOG=str(self.log), FIXTURE_REPO=str(self.repo),
                        REAL_GIT=real_git, REAL_BASH=shutil.which('bash'),
                        APP_IMAGE=IMAGE, SSH_HOST='fixture.invalid', SSH_USER='fixture',
                        SSH_PASSWORD='fixture-ssh-password', SSH_PORT='2222',
                        GITHUB_TOKEN='fixture-ghcr-token', GITHUB_ACTOR='fixture-bot',
                        GITHUB_SHA=sha, GITHUB_RUN_ID='12345', GITHUB_RUN_ATTEMPT='2',
                        FAIL_STAGE='')

    def git(self, executable, *args):
        return subprocess.check_output([executable, '-C', str(self.repo), *args],
                                       cwd=ROOT, text=True, stderr=subprocess.PIPE)

    def server_files(self):
        return {str(path.relative_to(self.prod)): path.read_bytes()
                for path in self.prod.rglob('*') if path.is_file()}

    def run_handoff(self, failure=''):
        result = subprocess.run([self.env['REAL_BASH'], str(SCRIPT)], cwd=ROOT,
                                env=dict(self.env, FAIL_STAGE=failure),
                                text=True, capture_output=True, timeout=20)
        events = ([json.loads(line) for line in self.log.read_text().splitlines()]
                  if self.log.exists() else [])
        # Failure paths must remove both uploaded archives and Docker credentials.
        self.assertEqual([], list(self.tmp.iterdir()), result.stderr)
        self.assertEqual([], list(self.remote.glob('.bunch-blue-green-*.tar.gz')))
        self.assertEqual(self.original_server_files, self.server_files())
        for event in events:
            if 'config' in event:
                self.assertFalse(Path(event['config']).exists())
        self.assertNotIn(self.env['GITHUB_TOKEN'], result.stdout + result.stderr)
        self.assertNotIn(self.env['SSH_PASSWORD'], result.stdout + result.stderr)
        return result, events

    def test_uploads_committed_assets_and_deploys_after_pull_in_same_auth_session(self):
        result, events = self.run_handoff()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(['upload', 'ssh', 'login', 'pull', 'deploy'],
                         [event['event'] for event in events])
        self.assertEqual(1, len({event['config'] for event in events if 'config' in event}))
        release = self.remote / 'bunch-deploy/releases' / self.env['GITHUB_SHA']
        self.assertEqual('committed deployment script\n',
                         (release / 'deploy/blue-green/deploy.py').read_text())
        self.assertFalse(list(release.rglob('.env')))

    def test_failed_upload_never_opens_auth_session_or_deploys(self):
        result, events = self.run_handoff('upload')
        self.assertEqual(31, result.returncode, result.stderr)
        self.assertEqual(['upload'], [event['event'] for event in events])

    def test_failed_login_never_pulls_or_deploys(self):
        result, events = self.run_handoff('login')
        self.assertEqual(32, result.returncode, result.stderr)
        self.assertEqual(['upload', 'ssh', 'login'], [event['event'] for event in events])

    def test_failed_pull_never_deploys(self):
        result, events = self.run_handoff('pull')
        self.assertEqual(33, result.returncode, result.stderr)
        self.assertEqual(['upload', 'ssh', 'login', 'pull'],
                         [event['event'] for event in events])

    def test_missing_initialization_fails_before_any_app_operation(self):
        (self.prod / '.blue-green/active.conf').unlink()
        self.original_server_files = self.server_files()
        result, events = self.run_handoff()
        self.assertNotEqual(0, result.returncode)
        self.assertIn('Blue-green setup is missing', result.stderr)
        self.assertEqual(['upload', 'ssh'], [event['event'] for event in events])
        self.assertFalse((self.remote / 'bunch-deploy').exists())

    def test_deploy_failure_is_propagated_and_credentials_are_removed(self):
        result, events = self.run_handoff('deploy')
        self.assertEqual(34, result.returncode, result.stderr)
        self.assertEqual(['upload', 'ssh', 'login', 'pull', 'deploy'],
                         [event['event'] for event in events])

    def test_missing_tunnel_confirmation_fails_before_any_app_operation(self):
        (self.prod / '.blue-green/tunnel-ready').unlink()
        self.original_server_files = self.server_files()
        result, events = self.run_handoff()
        self.assertNotEqual(0, result.returncode)
        self.assertIn('API Tunnel routing is not confirmed', result.stderr)
        self.assertEqual(['upload', 'ssh'], [event['event'] for event in events])
        self.assertFalse((self.remote / 'bunch-deploy').exists())


if __name__ == '__main__':
    unittest.main()
