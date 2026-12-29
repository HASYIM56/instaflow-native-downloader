import importlib.util
import pathlib
import tempfile
import unittest

MODULE_PATH = pathlib.Path(__file__).resolve().parent.parent / "tools" / "dep_compatibility_audit.py"
SPEC = importlib.util.spec_from_file_location("dep_compatibility_audit", MODULE_PATH)
assert SPEC and SPEC.loader
audit = importlib.util.module_from_spec(SPEC)
import sys
sys.modules["dep_compatibility_audit"] = audit
SPEC.loader.exec_module(audit)


class TestVersionStability(unittest.TestCase):
    def test_accepts_stable_versions(self):
        for ver in ("8.14.9", "2.0.21-1.0.28", "2026.12.12", "v1.9.6", "2024.11.00", "4.16.1", "2.12.0"):
            self.assertTrue(audit.is_stable_version(ver), f"Expected stable: {ver}")
            self.assertEqual(audit.classify_release_channel(ver), "stable")

    def test_rejects_prerelease_variants(self):
        cases = {
            "2.12.0-alpha01": "alpha",
            "2.12.0-beta02": "beta",
            "2.12.0-rc01": "rc",
            "1.0.0-SNAPSHOT": "snapshot",
            "2026.12.12.dev0": "prerelease",
            "1.0.0a1": "alpha",
            "1.0.0b2": "beta",
            "1.0.0rc1": "rc",
            "2.3.0-M1": "prerelease",
        }
        for ver, expected in cases.items():
            self.assertFalse(audit.is_stable_version(ver), f"Expected unstable: {ver}")
            self.assertEqual(audit.classify_release_channel(ver), expected, f"Mismatch for {ver}")

    def test_compare_status_respects_hold_major(self):
        self.assertEqual(audit.compare_status("8.13.0", "8.13.2", hold_major=True), "patch-available")
        self.assertEqual(audit.compare_status("8.13.2", "9.5.3", hold_major=True), "major-held")
        self.assertEqual(audit.compare_status("2.11.0", "2.12.0", hold_major=True), "minor-available")
        self.assertEqual(audit.compare_status("6.1.1", "6.1.1", hold_major=False), "up-to-date")


class TestRepoAudit(unittest.TestCase):
    def test_repo_offline_audit_has_no_critical_or_high_findings(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        report = audit.run_audit(repo_root, online=False)
        sc = report["severityCounts"]
        self.assertEqual(sc["critical"], 0, f"Unexpected critical findings: {report['findings']}")
        self.assertEqual(sc["high"], 0, f"Unexpected high findings: {report['findings']}")
        self.assertTrue(report["summary"]["gradleWrapper"]["sha256Pinned"])
        self.assertFalse(report["summary"]["androidBuild"]["hasLegacyKotlinOptions"])
        self.assertTrue(report["summary"]["androidBuild"]["hasCompilerOptions"])
        # Deprecated jakewharton converter has been migrated to official Square converter-kotlinx-serialization
        dep_components = [f["component"] for f in report["findings"] if f["category"] == "deprecation"]
        self.assertNotIn("com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter", dep_components)
        versions, libs = audit.parse_version_catalog(repo_root / "android-app" / "gradle" / "libs.versions.toml")
        lib_coords = {(g, n, ver) for g, n, ver in libs}
        self.assertIn(("com.squareup.retrofit2", "converter-kotlinx-serialization", versions["retrofit"]), lib_coords)

    def test_detects_missing_checksum_unpinned_pip_and_eol_runtime(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "android-app/gradle/wrapper").mkdir(parents=True)
            (root / "android-app/gradle/wrapper/gradle-wrapper.properties").write_text(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14.3-bin.zip\n"
                "validateDistributionUrl=true\n",
                encoding="utf-8",
            )
            (root / "android-app/gradle/libs.versions.toml").write_text(
                '[versions]\nagp = "8.13.0"\nkotlin = "2.1.0"\nksp = "2.0.21-1.0.28"\nchaquopy = "17.2.0"\n'
                '[libraries]\n'
                'ffmpeg = { group = "com.arthenica", name = "ffmpeg-kit-full", version = "6.0" }\n'
                'retrofit-old = { group = "com.jakewharton.retrofit", name = "retrofit2-kotlinx-serialization-converter", version = "1.0.0" }\n',
                encoding="utf-8",
            )
            (root / "android-app/app").mkdir(parents=True)
            (root / "android-app/app/build.gradle.kts").write_text(
                "android { minSdk = 21\n kotlinOptions { jvmTarget = \"21\" } }\n"
                "chaquopy { defaultConfig { version = \"3.11\"\n pip { install(\"yt-dlp\") } } }\n",
                encoding="utf-8",
            )
            (root / "backend").mkdir(parents=True)
            (root / "backend/go.mod").write_text("module example.com/app\n\ngo 1.23.0\n", encoding="utf-8")
            (root / "backend/Dockerfile").write_text("FROM golang:1.23-alpine\nFROM alpine:3.20\n", encoding="utf-8")
            (root / ".github/workflows").mkdir(parents=True)
            (root / ".github/workflows/ci.yml").write_text(
                "jobs:\n  build:\n    steps:\n      - uses: actions/checkout@v7\n      - uses: actions/upload-artifact@v4\n",
                encoding="utf-8",
            )

            report = audit.run_audit(root, online=False)
            cats = {(f["severity"], f["category"], f["component"]) for f in report["findings"]}
            self.assertIn(("high", "security", "gradle-wrapper"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/ksp"), cats)
            self.assertIn(("critical", "deprecation", "com.arthenica:ffmpeg-kit-full"), cats)
            self.assertIn(("medium", "deprecation", "com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter"), cats)
            self.assertIn(("high", "pinning", "chaquopy:yt-dlp"), cats)
            self.assertIn(("high", "eol", "backend/go.mod"), cats)
            self.assertIn(("high", "eol", "backend/Dockerfile"), cats)
            self.assertIn(("medium", "outdated-action", "ci.yml:5"), cats)

    def test_online_audit_uses_mock_fetcher_and_filters_prereleases(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent

        def fake_fetcher(url: str, **kwargs):
            if "maven-metadata.xml" in url and "ffmpeg-kit-16kb" in url:
                return "<metadata><versioning><versions><version>6.1.1</version><version>7.0.0-alpha1</version></versions></versioning></metadata>"
            if "maven-metadata.xml" in url and "com/android/tools/build/gradle" in url:
                return "<metadata><versioning><versions><version>8.13.2</version><version>9.6.0-rc1</version><version>9.5.3</version></versions></versioning></metadata>"
            if "chaquo.com/pypi-13.1/brotli" in url:
                return '<a href="x">Brotli-1.0.7-12-cp311-cp311-android_21_arm64_v8a.whl</a>'
            if "chaquo.com/pypi-13.1/pycryptodomex" in url:
                return '<a href="x">pycryptodomex-3.21.0-0-cp311-cp311-android_24_arm64_v8a.whl</a>'
            if "pypi.org/pypi/" in url:
                return '{"info":{"version":"2026.12.12"},"releases":{"2026.12.12":{},"2026.12.20a1":{}}}'
            if "api.github.com/repos/ggml-org/whisper.cpp" in url:
                return '{"tag_name":"v1.9.6","prerelease":false,"draft":false}'
            return "<metadata><versioning><versions><version>1.0.0</version></versions></versioning></metadata>"

        report = audit.run_audit(repo_root, online=True, fetcher=fake_fetcher)
        by_name = {u["name"]: u for u in report["upstreamChecks"]}
        self.assertEqual(by_name["com.moizhassan.ffmpeg:ffmpeg-kit-16kb"]["latest_stable"], "6.1.1")
        self.assertEqual(by_name["com.moizhassan.ffmpeg:ffmpeg-kit-16kb"]["status"], "up-to-date")
        self.assertEqual(by_name["com.android.tools.build:gradle"]["latest_stable"], "9.5.3")
        self.assertEqual(by_name["com.android.tools.build:gradle"]["status"], "major-held")
        self.assertEqual(by_name["brotli"]["latest_stable"], "1.0.7")
        self.assertEqual(by_name["yt-dlp"]["latest_stable"], "2026.12.12")
        self.assertEqual(by_name["ggml-org/whisper.cpp"]["latest_stable"], "v1.9.6")

    def test_detects_incompatible_dependabot_pr_combinations(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "android-app/gradle/wrapper").mkdir(parents=True)
            (root / "android-app/gradle/wrapper/gradle-wrapper.properties").write_text(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.9.4-bin.zip\n"
                "distributionSha256Sum=" + "a" * 64 + "\n"
                "validateDistributionUrl=true\n",
                encoding="utf-8",
            )
            (root / "android-app/gradle/libs.versions.toml").write_text(
                "[versions]\n"
                'agp = "8.13.2"\n'
                'kotlin = "2.0.21"\n'
                'ksp = "2.0.21-1.0.28"\n'
                'coreKtx = "1.20.0"\n'
                'navigationCompose = "2.10.2"\n'
                'hilt = "2.52"\n'
                'hiltWork = "1.4.0"\n'
                'work = "2.12.0"\n'
                'appcompat = "1.8.0"\n'
                'kotlinxSerialization = "1.13.0"\n'
                'coroutines = "1.11.0"\n'
                'mockk = "1.14.13"\n',
                encoding="utf-8",
            )
            (root / "android-app/app").mkdir(parents=True)
            (root / "android-app/app/build.gradle.kts").write_text(
                "android { compileSdk = 36\n minSdk = 26 }\n",
                encoding="utf-8",
            )
            (root / "backend").mkdir(parents=True)
            (root / "backend/go.mod").write_text("module example.com/app\n\ngo 1.26.0\n", encoding="utf-8")
            (root / "backend/Dockerfile").write_text("FROM golang:1.27-alpine\nFROM alpine:3.25\n", encoding="utf-8")
            (root / "package.json").write_text(
                '{"devDependencies":{"@types/node":"^26.6.12"}}\n',
                encoding="utf-8",
            )
            (root / ".github/workflows").mkdir(parents=True)
            (root / ".github/workflows/ci.yml").write_text(
                "permissions:\n  contents: read\n"
                "jobs:\n  web:\n    timeout-minutes: 10\n    steps:\n"
                "      - uses: actions/setup-node@8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce\n"
                "        with:\n          node-version: '22'\n",
                encoding="utf-8",
            )

            report = audit.run_audit(root, online=False)
            cats = {(f["severity"], f["category"], f["component"]) for f in report["findings"]}
            self.assertIn(("critical", "compatibility", "agp/gradle"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/kotlinxSerialization"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/coroutines"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/mockk"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/coreKtx"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/navigationCompose"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/hiltWork"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/work"), cats)
            self.assertIn(("critical", "compatibility", "kotlin/appcompat"), cats)
            self.assertIn(("critical", "compatibility", "android-sdk/coreKtx"), cats)
            self.assertIn(("critical", "compatibility", "android-sdk/navigationCompose"), cats)
            self.assertIn(("critical", "compatibility", "android-sdk/hiltWork"), cats)
            self.assertIn(("critical", "compatibility", "hilt/hiltWork"), cats)
            self.assertIn(("high", "compatibility", "@types/node"), cats)
            self.assertIn(("warning", "compatibility", "backend/Dockerfile"), cats)

    def test_detects_kotlin_25_exceeding_agp_813(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "android-app/gradle/wrapper").mkdir(parents=True)
            (root / "android-app/gradle/wrapper/gradle-wrapper.properties").write_text(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14.9-bin.zip\n"
                "distributionSha256Sum=" + "a" * 64 + "\n"
                "validateDistributionUrl=true\n",
                encoding="utf-8",
            )
            (root / "android-app/gradle/libs.versions.toml").write_text(
                '[versions]\nagp = "8.13.2"\nkotlin = "2.5.0"\nksp = "2.3.16"\n',
                encoding="utf-8",
            )
            report = audit.run_audit(root, online=False)
            cats = {(f["severity"], f["category"], f["component"]) for f in report["findings"]}
            self.assertIn(("critical", "compatibility", "agp/kotlin"), cats)

    def test_detects_hilt_261_incompatible_with_kotlin_2021(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "android-app/gradle/wrapper").mkdir(parents=True)
            (root / "android-app/gradle/wrapper/gradle-wrapper.properties").write_text(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14.9-bin.zip\n"
                "distributionSha256Sum=" + "a" * 64 + "\n"
                "validateDistributionUrl=true\n",
                encoding="utf-8",
            )
            (root / "android-app/gradle/libs.versions.toml").write_text(
                '[versions]\nagp = "8.13.2"\nkotlin = "2.0.21"\nksp = "2.0.21-1.0.28"\nhilt = "2.61"\n',
                encoding="utf-8",
            )
            report = audit.run_audit(root, online=False)
            cats = {(f["severity"], f["category"], f["component"]) for f in report["findings"]}
            self.assertIn(("critical", "compatibility", "kotlin/hilt"), cats)

    def test_hilt_255_is_compatible_with_kotlin_2021(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "android-app/gradle/wrapper").mkdir(parents=True)
            (root / "android-app/gradle/wrapper/gradle-wrapper.properties").write_text(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14.9-bin.zip\n"
                "distributionSha256Sum=" + "a" * 64 + "\n"
                "validateDistributionUrl=true\n",
                encoding="utf-8",
            )
            (root / "android-app/gradle/libs.versions.toml").write_text(
                '[versions]\nagp = "8.13.2"\nkotlin = "2.0.21"\nksp = "2.0.21-1.0.28"\nhilt = "2.55"\nhiltWork = "1.2.0"\n',
                encoding="utf-8",
            )
            report = audit.run_audit(root, online=False)
            hilt_findings = [f for f in report["findings"] if "hilt" in f["component"]]
            self.assertEqual(hilt_findings, [])


if __name__ == "__main__":
    unittest.main()
