#!/usr/bin/env python3
"""Exercise the runtime source boundary without Rust, NDK or network access."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "build_agent2api_android.sh"


class PinnedRuntimeSourceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="minis-a2a-build-test-")
        self.addCleanup(self.tmp.cleanup)
        root = Path(self.tmp.name)
        self.source = root / "source"
        self.source.mkdir()
        self.git("init", "-q")
        self.git("config", "user.name", "Runtime fixture")
        self.git("config", "user.email", "runtime-fixture@example.invalid")
        self.git("config", "core.autocrlf", "false")
        (self.source / "README.md").write_text("Original source\n")
        (self.source / ".gitignore").write_text("target/\n.cache/\n")
        (self.source / "runtime.txt").write_text("upstream\n")
        (self.source / "desktop-tauri/src-tauri").mkdir(parents=True)
        self.git("add", ".")
        self.git("commit", "-qm", "Pinned source")
        revision = self.git("rev-parse", "HEAD").stdout.strip()
        (self.source / "runtime.txt").write_text("patched\n")
        (self.source / "native.txt").write_text("new native source\n")
        self.git("add", ".")
        patch = self.git("diff", "--cached", "--binary").stdout.encode()
        self.git("reset", "--hard", "HEAD")
        repo = root / "minis"
        (repo / "scripts").mkdir(parents=True)
        shutil.copyfile(SCRIPT, repo / "scripts/build_agent2api_android.sh")
        native = repo / "native/agent2api"
        (native / "patches").mkdir(parents=True)
        (native / "patches/0001-minis-native-routing.patch").write_bytes(patch)
        (native / "upstream.lock.json").write_text(json.dumps({
            "repository": str(self.source), "revision": revision,
            "patch_sha256": hashlib.sha256(patch).hexdigest(),
            "ndk": "29.0.14206865",
        }))
        self.script = repo / "scripts/build_agent2api_android.sh"
        self.calls = root / "cargo-called"
        commands = root / "bin"
        commands.mkdir()
        cargo = commands / "cargo"
        cargo.write_text('#!/bin/sh\nprintf "called\\n" >> "$MINIS_FIXTURE_CALLS"\n')
        cargo.chmod(0o755)
        self.env = {
            **os.environ, "PATH": str(commands) + os.pathsep + os.environ["PATH"],
            "MINIS_A2A_SOURCE_DIR": str(self.source), "MINIS_A2A_TEST_ONLY": "1",
            "MINIS_FIXTURE_CALLS": str(self.calls), "MINIS_A2A_COMPONENT": "server",
        }

    def git(self, *args):
        return subprocess.run(["git", "-C", str(self.source), *args], check=True,
                              capture_output=True, text=True)

    def run_script(self):
        return subprocess.run(["bash", str(self.script)], env=self.env,
                              capture_output=True, text=True)

    def assert_rejected_before_cargo(self):
        self.calls.unlink(missing_ok=True)
        result = self.run_script()
        self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertFalse(self.calls.exists(), "Dirty source reached the build command")

    def test_clean_source_applies_patch_and_builds(self):
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual((self.source / "native.txt").read_text(), "new native source\n")
        self.assertTrue(self.calls.exists())

    def test_exact_patch_can_be_reused_unstaged_or_staged(self):
        self.assertEqual(self.run_script().returncode, 0)
        self.assertEqual(self.run_script().returncode, 0)
        self.git("add", ".")
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_extra_tracked_change_is_rejected(self):
        self.assertEqual(self.run_script().returncode, 0)
        (self.source / "README.md").write_text("Unexpected build input\n")
        self.assert_rejected_before_cargo()

    def test_extra_staged_change_is_rejected(self):
        self.assertEqual(self.run_script().returncode, 0)
        (self.source / "README.md").write_text("Unexpected staged source\n")
        self.git("add", "README.md")
        self.assert_rejected_before_cargo()

    def test_extra_tracked_file_is_rejected(self):
        self.assertEqual(self.run_script().returncode, 0)
        (self.source / "extra-build-input.rs").write_text("fn extra() {}\n")
        self.git("add", "extra-build-input.rs")
        self.assert_rejected_before_cargo()

    def test_deleted_tracked_file_is_rejected(self):
        self.assertEqual(self.run_script().returncode, 0)
        (self.source / "README.md").unlink()
        self.assert_rejected_before_cargo()

    def test_staged_extra_change_is_rejected_even_if_worktree_restored(self):
        self.assertEqual(self.run_script().returncode, 0)
        (self.source / "README.md").write_text("Unexpected staged-only source\n")
        self.git("add", "README.md")
        (self.source / "README.md").write_text("Original source\n")
        self.assert_rejected_before_cargo()

    def test_staged_deletion_is_rejected_even_if_worktree_restored(self):
        self.assertEqual(self.run_script().returncode, 0)
        self.git("rm", "README.md")
        (self.source / "README.md").write_text("Original source\n")
        self.assert_rejected_before_cargo()

    def test_validation_preserves_caller_index(self):
        before = (self.source / ".git/index").read_bytes()
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(before, (self.source / ".git/index").read_bytes())

    def test_untracked_build_script_is_rejected(self):
        self.assertEqual(self.run_script().returncode, 0)
        (self.source / "build.rs").write_text('fn main() { println!("cargo:rustc-cfg=extra"); }\n')
        self.assert_rejected_before_cargo()

    def test_gitignored_cache_is_allowed(self):
        cache = self.source / "target"
        cache.mkdir()
        (cache / "cached-input").write_text("cache\n")
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_linked_git_worktree_is_reused_without_reinitializing(self):
        worktree = Path(self.tmp.name) / "worktree"
        self.git("worktree", "add", "--detach", str(worktree), "HEAD")
        (worktree / "desktop-tauri/src-tauri").mkdir(parents=True)
        self.assertTrue((worktree / ".git").is_file())
        remotes = self.git("remote", "-v").stdout
        self.env["MINIS_A2A_SOURCE_DIR"] = str(worktree)
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(remotes, self.git("remote", "-v").stdout)

    def test_wrong_ndk_revision_is_rejected_before_cargo(self):
        self.assertEqual(self.run_script().returncode, 0)
        ndk = Path(self.tmp.name) / "wrong-ndk"
        ndk.mkdir()
        (ndk / "source.properties").write_text("Pkg.Revision = 28.0.0\n")
        self.env["ANDROID_NDK_HOME"] = str(ndk)
        self.env["MINIS_A2A_TEST_ONLY"] = "0"
        self.assert_rejected_before_cargo()

    def test_git_normalized_crlf_checkout_is_accepted(self):
        self.git("config", "core.autocrlf", "true")
        self.git("reset", "--hard", "HEAD")
        (self.source / "README.md").write_bytes(b"Original source\r\n")
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
