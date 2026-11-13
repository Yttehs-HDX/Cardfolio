import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parent / "install-sandbox.sh"
RUNNER = Path(__file__).resolve().parent / "run-sandbox-tests.sh"
DEVICE_INSTALLER = Path(__file__).resolve().parent / "install-devicecheck.sh"
SCOPED_RESTORE = Path(__file__).resolve().parent / "scoped-restore-devicecheck.sh"
RESTORE_INSTALLER = Path(__file__).resolve().parent / "install-restorecheck.sh"
RESTORE_RUNNER = Path(__file__).resolve().parent / "run-restorecheck-tests.sh"


class SandboxInstallerTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.write(self.root / "gradlew", '#!/usr/bin/env bash\nexit 0\n')
        build_tools = self.root / "sdk/build-tools/36.0.0"
        build_tools.mkdir(parents=True)
        self.write(self.bin / "adb", '''#!/usr/bin/env bash
printf '%s\\n' "$*" >> "$ADB_LOG"
shift 2
case "$*" in
  get-state) echo "${FAKE_STATE:-device}";;
  'shell getprop ro.kernel.qemu') echo "${FAKE_QEMU:-1}";;
  'shell getprop ro.product.model') echo "${FAKE_MODEL:-PJF110}";;
  'shell pm list packages') [[ ${FAKE_PM_FAILURE:-0} == 1 ]] && exit 1; [[ ${INSTALLED:-0} == 1 ]] && echo "package:${FAKE_INSTALLED:-com.shettydev.cardfolio.sandbox}"; exit 0;;
  'shell pm list packages -u') [[ ${FAKE_PM_FAILURE:-0} == 1 ]] && exit 1; [[ ${INSTALLED:-0} == 1 ]] && echo "package:${FAKE_INSTALLED:-com.shettydev.cardfolio.restorecheck}"; exit 0;;
  'shell pm path com.shettydev.cardfolio.sandbox'|'shell pm path com.shettydev.cardfolio.sandbox.test') echo package:/data/app/base.apk;;
  'shell pm path com.shettydev.cardfolio.safetycheck'|'shell pm path com.shettydev.cardfolio.safetycheck.test') echo package:/data/app/base.apk;;
  'shell pm path com.shettydev.cardfolio.restorecheck'|'shell pm path com.shettydev.cardfolio.restorecheck.test') echo package:/data/app/base.apk;;
  pull*) touch "$3";;
  'shell pm list instrumentation') echo "${FAKE_INSTRUMENTATION:-instrumentation:com.shettydev.cardfolio.sandbox.test/com.shettydev.cardfolio.SandboxTestRunner (target=com.shettydev.cardfolio.sandbox)}";;
  'shell am instrument -w com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.SandboxTestRunner') echo 'OK (75 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.backup.PortableRestorePrototypeTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (5 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.ImageSafetyTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (2 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.AppStorageTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (3 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.ImageEditorConcurrencyTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (1 test)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.WalletTouchRefinementTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.WalletGestureTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.WalletTopBarTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.CardEditorBackTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.CardAccessibilityTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.WalletCarouselInteractionTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.ReducedMotionInteractionTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.WalletPendingReorderTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.CardDetailNavigationTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.CardDetailNoMotionTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.WalletSettingsNavigationTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.WalletLayoutSwitcherTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (1 test)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.backup.PortableSnapshotExporterTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (5 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.backup.BackupScreenUiTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (2 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.backup.BackupTransferDeviceTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (1 test)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.backup.BackupPickerDeviceTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (1 test)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.backup.PinnedImageDirectoryTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (4 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.wealthfolio.RemoteCredentialCancellationTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (2 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.wealthfolio.RemoteCredentialDeletionTest com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner') echo 'OK (5 tests)';;
  'shell am instrument -w -e class com.shettydev.cardfolio.SandboxRestoreMigrationTest com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.backup.PinnedRegularFileTest com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner'|'shell am instrument -w -e class com.shettydev.cardfolio.backup.SandboxInPlaceRecoveryTest com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner') echo 'OK (1 test)';;
esac
''')
        self.write(self.bin / "cmp", '''#!/usr/bin/env bash
[[ ${FAKE_APK_MISMATCH:-0} != 1 ]]
''')
        self.write(build_tools / "aapt", '''#!/usr/bin/env bash
if [[ $2 == badging ]]; then
  if [[ $3 == *restorecheck* ]]; then package=com.shettydev.cardfolio.restorecheck; elif [[ $3 == *devicecheck* ]]; then package=com.shettydev.cardfolio.safetycheck; else package=com.shettydev.cardfolio.sandbox; fi
  if [[ $3 == *androidTest* ]]; then echo "package: name='$package.test'"; else echo "package: name='${FAKE_PACKAGE:-$package}'"; fi
else
  if [[ $3 == *restorecheck* ]]; then package=com.shettydev.cardfolio.restorecheck; elif [[ $3 == *devicecheck* ]]; then package=com.shettydev.cardfolio.safetycheck; else package=com.shettydev.cardfolio.sandbox; fi
  echo "android:targetPackage(0x01010021)=\\"${FAKE_TARGET:-$package}\\""
  if [[ ${FAKE_FRESH_RUNNER:-0} == 1 ]]; then echo 'android:name(0x01010003)="com.shettydev.cardfolio.FreshRestoreTestRunner"'; elif [[ ${FAKE_SCOPED_RUNNER:-0} == 1 ]]; then echo 'android:name(0x01010003)="com.shettydev.cardfolio.ScopedRestoreTestRunner"'; else echo 'android:name(0x01010003)="com.shettydev.cardfolio.SandboxTestRunner"'; fi
fi
''')
        self.write(build_tools / "apksigner", '''#!/usr/bin/env bash
if [[ $3 == *installed.apk && ${BAD_CERT:-0} == 1 ]] || [[ $3 == *androidTest* && ${BAD_TEST_CERT:-0} == 1 ]]; then echo 'Signer #1 certificate SHA-256 digest: bad'; else echo 'Signer #1 certificate SHA-256 digest: good'; fi
''')
        self.env = dict(os.environ, ANDROID_HOME=str(self.root / "sdk"), ADB_LOG=str(self.root / "adb.log"), PATH=f"{self.bin}:{os.environ['PATH']}")

    def tearDown(self):
        self.tmp.cleanup()

    @staticmethod
    def write(path, contents):
        path.write_text(contents)
        path.chmod(0o755)

    def run_script(self, *args, **env):
        return subprocess.run([str(SCRIPT), *args], env=dict(self.env, **env), text=True, capture_output=True)

    def commands(self):
        log = self.root / "adb.log"
        return log.read_text().splitlines() if log.exists() else []

    def test_requires_serial_and_rejects_production_id(self):
        self.assertNotEqual(0, self.run_script().returncode)
        self.assertNotEqual(0, self.run_script("com.shettydev.cardfolio").returncode)
        self.assertEqual([], self.commands())

    def test_stops_on_offline_device_or_wrong_package(self):
        self.assertNotEqual(0, self.run_script("emulator-5558", FAKE_STATE="offline").returncode)
        self.assertNotEqual(0, self.run_script("emulator-5558", FAKE_PACKAGE="com.shettydev.cardfolio").returncode)
        self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_signature_mismatch_stops_before_install(self):
        result = self.run_script("emulator-5558", INSTALLED="1", BAD_CERT="1")
        self.assertNotEqual(0, result.returncode, result.stderr)
        self.assertIn("Signature mismatch", result.stderr)
        self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_package_manager_failure_stops_before_install(self):
        result = self.run_script("emulator-5558", FAKE_PM_FAILURE="1")
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_different_test_apk_signature_stops_before_install(self):
        result = self.run_script("emulator-5558", BAD_TEST_CERT="1")
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_installs_only_sandbox_without_cleanup(self):
        result = self.run_script("emulator-5558")
        self.assertEqual(0, result.returncode, result.stderr)
        commands = self.commands()
        self.assertTrue(all(c.startswith("-s emulator-5558 ") for c in commands))
        installs = [c for c in commands if " install " in f" {c} "]
        self.assertEqual(2, len(installs))
        self.assertTrue(all(" -r " in f" {c} " for c in installs))
        self.assertTrue(all("sandbox" in c for c in installs))
        self.assertFalse(any("uninstall" in c or "pm clear" in c for c in commands))

    def test_runner_rejects_missing_or_production_target(self):
        for args in ([], ["com.shettydev.cardfolio"], ["9a0b93c5"]):
            result = subprocess.run([str(RUNNER), *args], env=self.env, capture_output=True)
            self.assertNotEqual(0, result.returncode)
        self.assertEqual([], self.commands())

    def test_runner_rejects_unexpected_instrumentation_target(self):
        result = subprocess.run([str(RUNNER), "emulator-5558"], env=dict(self.env, FAKE_INSTRUMENTATION="instrumentation:bad (target=com.shettydev.cardfolio)"), capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" am instrument " in f" {c} " for c in self.commands()))

    def test_runner_rejects_mismatched_installed_apk(self):
        result = subprocess.run([str(RUNNER), "emulator-5558"], env=dict(self.env, FAKE_APK_MISMATCH="1"), cwd=self.root, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" am instrument " in f" {c} " for c in self.commands()))

    def test_device_installer_rejects_wrong_serial_and_existing_package(self):
        result = subprocess.run([str(DEVICE_INSTALLER), "com.shettydev.cardfolio"], env=self.env, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertEqual([], self.commands())
        env = dict(self.env, FAKE_QEMU="0", INSTALLED="1", FAKE_INSTALLED="com.shettydev.cardfolio.safetycheck")
        result = subprocess.run([str(DEVICE_INSTALLER), "9a0b93c5"], env=env, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_device_installer_never_replaces_an_existing_package(self):
        target = "instrumentation:com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.SandboxTestRunner (target=com.shettydev.cardfolio.safetycheck)"
        env = dict(self.env, FAKE_QEMU="0", FAKE_INSTRUMENTATION=target)
        result = subprocess.run([str(DEVICE_INSTALLER), "9a0b93c5"], env=env, text=True, capture_output=True)
        self.assertEqual(0, result.returncode, result.stderr)
        commands = self.commands()
        installs = [c for c in commands if " install " in f" {c} "]
        self.assertEqual(2, len(installs))
        self.assertTrue(all(" -t " in f" {c} " and " -R " in f" {c} " and " -r " not in f" {c} " for c in installs))
        self.assertTrue(all("devicecheck" in c for c in installs))
        self.assertFalse(any("uninstall" in c or "pm clear" in c for c in commands))

    def test_device_installer_rejects_mismatched_installed_apk(self):
        env = dict(self.env, FAKE_QEMU="0", FAKE_APK_MISMATCH="1")
        result = subprocess.run([str(DEVICE_INSTALLER), "9a0b93c5"], env=env, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" am instrument " in f" {c} " for c in self.commands()))

    def test_scoped_restore_never_updates_with_mismatched_signer(self):
        env = dict(self.env, FAKE_QEMU="0", FAKE_SCOPED_RUNNER="1", BAD_CERT="1")
        result = subprocess.run([str(SCOPED_RESTORE), "9a0b93c5", "restore"], env=env, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_scoped_restore_only_updates_test_packages_and_runs_one_class(self):
        target = "instrumentation:com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner (target=com.shettydev.cardfolio.safetycheck)"
        env = dict(self.env, FAKE_QEMU="0", FAKE_SCOPED_RUNNER="1", FAKE_INSTRUMENTATION=target)
        result = subprocess.run([str(SCOPED_RESTORE), "9a0b93c5", "restore"], env=env, text=True, capture_output=True)
        self.assertEqual(0, result.returncode, result.stderr)
        commands = self.commands()
        installs = [c for c in commands if " install " in f" {c} "]
        self.assertEqual(2, len(installs))
        self.assertTrue(all(" -r " in f" {c} " and "devicecheck" in c for c in installs))
        runs = [c for c in commands if " am instrument " in f" {c} "]
        self.assertEqual(1, len(runs))
        self.assertIn("com.shettydev.cardfolio.backup.PortableRestorePrototypeTest", runs[0])
        self.assertFalse(any("uninstall" in c or "pm clear" in c for c in commands))

    def test_scoped_runner_rejects_unknown_test_before_adb(self):
        result = subprocess.run([str(SCOPED_RESTORE), "9a0b93c5", "com.shettydev.cardfolio"], env=self.env, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertEqual([], self.commands())

    def test_new_scoped_modes_run_only_the_named_isolated_class(self):
        target = "instrumentation:com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner (target=com.shettydev.cardfolio.safetycheck)"
        env = dict(self.env, FAKE_QEMU="0", FAKE_SCOPED_RUNNER="1", FAKE_INSTRUMENTATION=target)
        cases = {
            "export": "com.shettydev.cardfolio.backup.PortableSnapshotExporterTest",
            "backup-ui": "com.shettydev.cardfolio.backup.BackupScreenUiTest",
            "backup-transfer": "com.shettydev.cardfolio.backup.BackupTransferDeviceTest",
            "backup-picker": "com.shettydev.cardfolio.backup.BackupPickerDeviceTest",
            "pinned-images": "com.shettydev.cardfolio.backup.PinnedImageDirectoryTest",
            "credential-cancellation": "com.shettydev.cardfolio.wealthfolio.RemoteCredentialCancellationTest",
            "credential-deletion": "com.shettydev.cardfolio.wealthfolio.RemoteCredentialDeletionTest",
            "touch": "com.shettydev.cardfolio.WalletTouchRefinementTest",
            "gestures": "com.shettydev.cardfolio.WalletGestureTest",
            "topbar": "com.shettydev.cardfolio.WalletTopBarTest",
            "editor-back": "com.shettydev.cardfolio.CardEditorBackTest",
            "accessibility": "com.shettydev.cardfolio.CardAccessibilityTest",
            "carousel": "com.shettydev.cardfolio.WalletCarouselInteractionTest",
            "reduced-motion": "com.shettydev.cardfolio.ReducedMotionInteractionTest",
            "pending-reorder": "com.shettydev.cardfolio.WalletPendingReorderTest",
            "detail": "com.shettydev.cardfolio.CardDetailNavigationTest",
            "detail-no-motion": "com.shettydev.cardfolio.CardDetailNoMotionTest",
            "settings": "com.shettydev.cardfolio.WalletSettingsNavigationTest",
            "layout-switcher": "com.shettydev.cardfolio.WalletLayoutSwitcherTest",
        }
        for mode, expected in cases.items():
            with self.subTest(mode=mode):
                (self.root / "adb.log").write_text("")
                result = subprocess.run([str(SCOPED_RESTORE), "9a0b93c5", mode], env=env, text=True, capture_output=True)
                self.assertEqual(0, result.returncode, result.stderr)
                commands = self.commands()
                self.assertTrue(all(c.startswith("-s 9a0b93c5 ") for c in commands))
                runs = [c for c in commands if " am instrument " in f" {c} "]
                self.assertEqual(1, len(runs))
                self.assertIn(f"-e class {expected}", runs[0])
                self.assertFalse(any("uninstall" in c or "pm clear" in c for c in commands))

    def test_fresh_restore_installer_requires_exact_device_and_absent_packages(self):
        target = "instrumentation:com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner (target=com.shettydev.cardfolio.restorecheck)"
        base = dict(self.env, FAKE_QEMU="0", FAKE_FRESH_RUNNER="1", FAKE_INSTRUMENTATION=target)
        for args, overrides in [([], {}), (["emulator-5554"], {}), (["9a0b93c5"], {"FAKE_STATE": "offline"}),
                                (["9a0b93c5"], {"FAKE_QEMU": "1"}), (["9a0b93c5"], {"FAKE_MODEL": "OTHER"}),
                                (["9a0b93c5"], {"FAKE_PACKAGE": "com.shettydev.cardfolio"}), (["9a0b93c5"], {"FAKE_TARGET": "com.shettydev.cardfolio"}),
                                (["9a0b93c5"], {"FAKE_FRESH_RUNNER": "0"}),
                                (["9a0b93c5"], {"BAD_TEST_CERT": "1"}), (["9a0b93c5"], {"FAKE_PM_FAILURE": "1"}),
                                (["9a0b93c5"], {"INSTALLED": "1"}),
                                (["9a0b93c5"], {"INSTALLED": "1", "FAKE_INSTALLED": "com.shettydev.cardfolio.restorecheck.test"})]:
            with self.subTest(args=args, overrides=overrides):
                (self.root / "adb.log").write_text("")
                result = subprocess.run([str(RESTORE_INSTALLER), *args], env=dict(base, **overrides), text=True, capture_output=True)
                self.assertNotEqual(0, result.returncode)
                self.assertFalse(any(" install " in f" {c} " for c in self.commands()))

    def test_fresh_restore_installer_only_creates_new_isolated_packages(self):
        target = "instrumentation:com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner (target=com.shettydev.cardfolio.restorecheck)"
        env = dict(self.env, FAKE_QEMU="0", FAKE_FRESH_RUNNER="1", FAKE_INSTRUMENTATION=target)
        result = subprocess.run([str(RESTORE_INSTALLER), "9a0b93c5"], env=env, text=True, capture_output=True)
        self.assertEqual(0, result.returncode, result.stderr)
        commands = self.commands()
        self.assertTrue(all(c.startswith("-s 9a0b93c5 ") for c in commands))
        installs = [c for c in commands if " install " in f" {c} "]
        self.assertEqual(2, len(installs))
        self.assertTrue(all(" -R " in f" {c} " and "restorecheck" in c for c in installs))
        self.assertFalse(any("uninstall" in c or "pm clear" in c or " am instrument " in f" {c} " for c in commands))

    def test_fresh_restore_runner_rejects_wrong_identity_and_apk(self):
        target = "instrumentation:com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner (target=com.shettydev.cardfolio.restorecheck)"
        base = dict(self.env, FAKE_QEMU="0", FAKE_FRESH_RUNNER="1", FAKE_INSTRUMENTATION=target)
        for args, overrides in [([], {}), (["9a0b93c5", "unknown"], {}), (["other", "migration"], {}),
                                (["9a0b93c5", "migration"], {"FAKE_STATE": "offline"}),
                                (["9a0b93c5", "migration"], {"FAKE_MODEL": "OTHER"}),
                                (["9a0b93c5", "migration"], {"FAKE_PACKAGE": "com.shettydev.cardfolio"}),
                                (["9a0b93c5", "migration"], {"FAKE_TARGET": "com.shettydev.cardfolio"}),
                                (["9a0b93c5", "migration"], {"FAKE_APK_MISMATCH": "1"})]:
            with self.subTest(args=args, overrides=overrides):
                (self.root / "adb.log").write_text("")
                result = subprocess.run([str(RESTORE_RUNNER), *args], env=dict(base, **overrides), capture_output=True)
                self.assertNotEqual(0, result.returncode)
                self.assertFalse(any(" am instrument " in f" {c} " for c in self.commands()))

    def test_fresh_restore_runner_only_runs_allowlisted_classes(self):
        target = "instrumentation:com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner (target=com.shettydev.cardfolio.restorecheck)"
        env = dict(self.env, FAKE_QEMU="0", FAKE_FRESH_RUNNER="1", FAKE_INSTRUMENTATION=target)
        for mode in ("migration", "pinned-file", "in-place"):
            with self.subTest(mode=mode):
                (self.root / "adb.log").write_text("")
                result = subprocess.run([str(RESTORE_RUNNER), "9a0b93c5", mode], env=env, capture_output=True)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertTrue(all(c.startswith("-s 9a0b93c5 ") for c in self.commands()))
                self.assertFalse(any("uninstall" in c or "pm clear" in c or " install " in f" {c} " for c in self.commands()))


if __name__ == "__main__":
    unittest.main()
