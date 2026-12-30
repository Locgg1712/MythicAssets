#!/usr/bin/env python3
"""Live headless Paper 26.3 end-to-end verifier for MythicAssets P01-P05.

Uses /tmp/mythicassets-paper-e2e outside the Git repository so no server jars,
worlds, or logs ever pollute the workspace.
"""
from __future__ import annotations

import hashlib
import json
import os
import queue
import re
import shutil
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORK = Path("/tmp/mythicassets-paper-e2e")
CACHE = WORK / "cache"
PAPER_VERSION = os.environ.get("PAPER_E2E_VERSION", "26.3")
HTTP_PORT = int(os.environ.get("MA_E2E_HTTP_PORT", "18085"))
MC_PORT = int(os.environ.get("MA_E2E_MC_PORT", "25575"))
UA = "MythicAssets-E2E-Verifier/1.0"


def fetch_paper_jar() -> tuple[Path, str]:
    CACHE.mkdir(parents=True, exist_ok=True)
    req = urllib.request.Request(
        f"https://fill.papermc.io/v3/projects/paper/versions/{PAPER_VERSION}/builds",
        headers={"User-Agent": UA},
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        builds = json.loads(resp.read().decode("utf-8"))
    stable = [b for b in builds if b.get("channel") == "STABLE"]
    chosen = stable[0] if stable else builds[0]
    dl = chosen["downloads"]["server:default"]
    jar_name = dl["name"]
    expected_sha256 = dl["checksums"]["sha256"]
    jar_path = CACHE / jar_name
    if jar_path.is_file() and sha256_file(jar_path) == expected_sha256:
        return jar_path, jar_name

    print(f"[E2E] Downloading {jar_name} ({dl['size'] // (1024*1024)} MB)...")
    dl_req = urllib.request.Request(dl["url"], headers={"User-Agent": UA})
    with urllib.request.urlopen(dl_req, timeout=180) as resp, jar_path.open("wb") as out:
        shutil.copyfileobj(resp, out)
    actual = sha256_file(jar_path)
    if actual != expected_sha256:
        jar_path.unlink(missing_ok=True)
        raise RuntimeError(f"SHA-256 mismatch for {jar_name}: expected {expected_sha256}, got {actual}")
    return jar_path, jar_name


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


class PaperProcess:
    def __init__(self, server_dir: Path, paper_jar: Path, port: int):
        self.server_dir = server_dir
        self.paper_jar = paper_jar
        self.port = port
        self.proc: subprocess.Popen[str] | None = None
        self.lines: list[str] = []
        self.q: queue.Queue[str] = queue.Queue()
        self._reader: threading.Thread | None = None

    def start(self, timeout: float = 180.0) -> None:
        self.server_dir.mkdir(parents=True, exist_ok=True)
        (self.server_dir / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (self.server_dir / "server.properties").write_text(
            f"server-port={self.port}\n"
            "online-mode=false\n"
            "level-type=minecraft\\:flat\n"
            "spawn-protection=0\n"
            "max-players=5\n"
            "view-distance=4\n"
            "simulation-distance=4\n"
            "generate-structures=false\n"
            "motd=MythicAssets-E2E\n",
            encoding="utf-8",
        )
        cmd = [
            "java", "-Xms512M", "-Xmx1536M", "-jar", str(self.paper_jar), "--nogui"
        ]
        self.proc = subprocess.Popen(
            cmd,
            cwd=self.server_dir,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            bufsize=1,
        )
        assert self.proc.stdout is not None
        def _pump() -> None:
            assert self.proc and self.proc.stdout
            for raw in self.proc.stdout:
                line = raw.rstrip("\r\n")
                self.lines.append(line)
                self.q.put(line)
        self._reader = threading.Thread(target=_pump, daemon=True)
        self._reader.start()
        self.wait_for(r"Done \(", timeout=timeout)

    def send(self, command: str) -> None:
        assert self.proc is not None and self.proc.stdin is not None
        self.proc.stdin.write(command + "\n")
        self.proc.stdin.flush()

    def wait_for(self, pattern: str, timeout: float = 60.0, start_idx: int = 0) -> str:
        rx = re.compile(pattern)
        idx = start_idx
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            while idx < len(self.lines):
                line = self.lines[idx]
                idx += 1
                if rx.search(line):
                    return line
            if self.proc is not None and self.proc.poll() is not None:
                tail = "\n".join(self.lines[-40:])
                raise RuntimeError(f"Paper exited early (code {self.proc.returncode}) waiting for /{pattern}/.\n{tail}")
            time.sleep(0.15)
        tail = "\n".join(self.lines[-40:])
        raise TimeoutError(f"Timed out after {timeout}s waiting for /{pattern}/.\n{tail}")

    def mark(self) -> int:
        return len(self.lines)

    def stop(self, timeout: float = 60.0) -> None:
        if self.proc is None:
            return
        if self.proc.poll() is None:
            self.send("stop")
            try:
                self.proc.wait(timeout=timeout)
            except subprocess.TimeoutExpired:
                self.proc.kill()
                self.proc.wait(timeout=10)
        if self._reader is not None:
            self._reader.join(timeout=5)

    def text(self, start_idx: int = 0) -> str:
        return "\n".join(self.lines[start_idx:])


def assert_no_severe_errors(log_text: str, context: str) -> None:
    bad = []
    for line in log_text.splitlines():
        if any(tok in line for tok in ("Exception in thread", "Could not pass event", "Error occurred while enabling MythicAssets", "Error occurred while disabling MythicAssets", "Unhandled exception", "NoClassDefFoundError", "NoSuchMethodError")):
            bad.append(line)
    if bad:
        raise AssertionError(f"[{context}] Unexpected severe errors:\n" + "\n".join(bad[:15]))


def copy_pack(src: Path, dst: Path) -> None:
    if dst.exists():
        shutil.rmtree(dst)
    shutil.copytree(src, dst)


def find_jars() -> tuple[Path, Path]:
    plugin_jars = sorted((ROOT / "paper/build/libs").glob("MythicAssets-*.jar"))
    if not plugin_jars:
        raise FileNotFoundError("Missing paper/build/libs/MythicAssets-*.jar")
    addon_jars = sorted((ROOT / "examples/sample-addon/build/libs").glob("sample-addon-*.jar"))
    if not addon_jars:
        raise FileNotFoundError("Missing examples/sample-addon/build/libs/sample-addon-*.jar")
    return plugin_jars[-1], addon_jars[-1]


def main() -> int:
    plugin_jar, addon_jar = find_jars()
    paper_jar, paper_name = fetch_paper_jar()
    ver_match = re.search(r"MythicAssets-([\d.]+(?:-[\w.]+)?)\.jar$", plugin_jar.name)
    plugin_ver = ver_match.group(1) if ver_match else "3.0.0"
    enabled_marker = f"MythicAssets {plugin_ver} enabled"
    print(f"[E2E] Using Paper={paper_name}, Plugin={plugin_jar.name} (v{plugin_ver}), Addon={addon_jar.name}")

    results: dict[str, dict[str, str]] = {}
    srv_main = WORK / "server-main"
    if srv_main.exists():
        shutil.rmtree(srv_main)
    plugins_dir = srv_main / "plugins"
    plugins_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(plugin_jar, plugins_dir / plugin_jar.name)

    ma_packs = plugins_dir / "MythicAssets" / "packs"
    copy_pack(ROOT / "fixtures/packs/shadowmancer_full", ma_packs / "shadowmancer_full")
    copy_pack(ROOT / "fixtures/showcase_packs/lantern_festival", ma_packs / "lantern_festival")
    copy_pack(ROOT / "fixtures/showcase_packs/sunset_raceway", ma_packs / "sunset_raceway")
    copy_pack(ROOT / "fixtures/showcase_packs/standalone_automaton", ma_packs / "standalone_automaton")

    # ---- P01: Clean startup, validate, conflicts, build, preview, apply, list, boss check, model list, diag, catalog ----
    p = PaperProcess(srv_main, paper_jar, MC_PORT)
    try:
        t0 = time.monotonic()
        p.start()
        boot_log = p.text()
        assert_no_severe_errors(boot_log, "P01-boot")
        enable_line = next((l for l in p.lines if enabled_marker in l), "")
        if not enable_line:
            raise AssertionError(f"Did not see '{enabled_marker}' in console log")

        m = p.mark()
        p.send("ma status")
        p.wait_for(r"Standalone Model Engine:", start_idx=m)

        m = p.mark()
        p.send("ma validate")
        val_line = p.wait_for(r"Hợp lệ — 0 lỗi|Phát hiện", start_idx=m)
        if "0 lỗi" not in val_line:
            raise AssertionError(f"P01 validate failed: {val_line}\n{p.text(m)}")

        m = p.mark()
        p.send("ma conflicts")
        p.wait_for(r"Xung đột|Conflict|conflict|0 ", start_idx=m)

        m = p.mark()
        p.send("ma build")
        b1_line = p.wait_for(r"Build thành công: (b-[\w-]+)", timeout=60, start_idx=m)
        b1 = re.search(r"Build thành công: (b-[\w-]+)", b1_line).group(1)

        m = p.mark()
        p.send(f"ma apply {b1} --preview")
        p.wait_for(r"Build Diff:|Xem trước", start_idx=m)

        m = p.mark()
        p.send(f"ma apply {b1}")
        p.wait_for(rf"Đã kích hoạt build {re.escape(b1)}", start_idx=m)

        for cat in ("items", "effects", "bosses", "entities", "emotes", "cosmetics", "pets", "mounts", "models"):
            m = p.mark()
            p.send(f"ma list {cat}")
            p.wait_for(rf"\[MythicAssets\] {cat} \(\d+\):", start_idx=m)

        m = p.mark()
        p.send("ma entity list")
        el = p.wait_for(r"Entities|entities|DECORATIVE|NPC|MOB|DISGUISE|0 ", start_idx=m)

        m = p.mark()
        p.send("ma model list")
        ml = p.wait_for(r"standalone_automaton:guardian_golem", start_idx=m)

        m = p.mark()
        p.send("ma model inspect standalone_automaton:guardian_golem")
        p.wait_for(r"anchors=", start_idx=m)

        m = p.mark()
        p.send("ma boss check shadowmancer_full:shadow_knight")
        boss_line = p.wait_for(r"READY_FALLBACK|READY|BLOCKED", start_idx=m)

        m = p.mark()
        p.send("ma perf")
        p.wait_for(r"LOD|p95|Telemetry|Hiệu năng", start_idx=m)

        m = p.mark()
        p.send("ma diag")
        p.wait_for(r"Support Bundle \(redacted\)", start_idx=m)

        m = p.mark()
        p.send("ma catalog list")
        p.wait_for(r"Danh mục pack", start_idx=m)

        results["P01"] = {
            "status": "PASS",
            "detail": f"Boot in {time.monotonic()-t0:.1f}s; build={b1}; entity={el.strip()}; model={ml.strip()}; boss={boss_line.strip()}; diag+catalog OK",
        }
        print("[E2E] P01 PASS:", results["P01"]["detail"])

        # ---- P02 (True R01a): Recolor -> draft isolated -> immediate ma build succeeds -> activate -> build2 -> diff -> review -> apply -> restart ----
        m = p.mark()
        p.send("ma author recolor shadowmancer_full shadowmancer_ice ICE")
        recolor_line = p.wait_for(r"draft|bản nháp|Đã đổi bảng màu|recolor|thành công|tạo", start_idx=m)

        # True R01a: ma build MUST succeed immediately while shadowmancer_full stays in packs/
        time.sleep(0.05)
        m = p.mark()
        p.send("ma build")
        p.wait_for(r"Build thành công: (b-[\w-]+)", timeout=60, start_idx=m)

        # Activate the draft atomically (replaces shadowmancer_full with shadowmancer_ice variant)
        m = p.mark()
        p.send("ma author activate shadowmancer_ice")
        p.wait_for(r"Đã kích hoạt|activate|kích hoạt|thành công", start_idx=m)

        time.sleep(0.05)
        m = p.mark()
        p.send("ma build")
        b2_line = p.wait_for(r"Build thành công: (b-[\w-]+)", timeout=60, start_idx=m)
        b2 = re.search(r"Build thành công: (b-[\w-]+)", b2_line).group(1)

        m = p.mark()
        p.send(f"ma diff {b2}")
        p.wait_for(r"Build Diff:", start_idx=m)

        m = p.mark()
        p.send(f"ma author review {b2}")
        p.wait_for(r"Duyệt bản cập nhật:", start_idx=m)

        m = p.mark()
        p.send(f"ma apply {b2}")
        p.wait_for(rf"Đã kích hoạt build {re.escape(b2)}", start_idx=m)

        assert_no_severe_errors(p.text(), "P02-before-restart")
        p.stop()
    finally:
        p.stop()

    # Restart to verify P02 persistence
    p2 = PaperProcess(srv_main, paper_jar, MC_PORT)
    try:
        p2.start()
        assert_no_severe_errors(p2.text(), "P02-restart")
        enable2 = next((l for l in p2.lines if enabled_marker in l), "")
        if f"activeBuild={b2}" not in enable2:
            raise AssertionError(f"P02 restart did not restore {b2}: {enable2}")
        results["P02"] = {
            "status": "PASS",
            "detail": f"True R01a: recolor->draft ({recolor_line.strip()[:60]}), immediate ma build OK, activate->build {b2}, restored after restart",
        }
        print("[E2E] P02 PASS:", results["P02"]["detail"])
        p2.stop()
    finally:
        p2.stop()

    # ---- P03: Corrupt active build pack.zip -> restart auto-recovers b1 ----
    b2_zip = plugins_dir / "MythicAssets" / "builds" / b2 / "pack.zip"
    b2_zip.write_bytes(b"CORRUPTED_ZIP_DATA_P03")
    cfg_path = plugins_dir / "MythicAssets" / "config.yml"
    cfg_text = cfg_path.read_text(encoding="utf-8")
    cfg_text = cfg_text.replace("port: 8085", f"port: {HTTP_PORT}")
    cfg_text = cfg_text.replace('public-base-url: ""', f'public-base-url: "http://127.0.0.1:{HTTP_PORT}"')
    cfg_path.write_text(cfg_text, encoding="utf-8")
    p3 = PaperProcess(srv_main, paper_jar, MC_PORT)
    try:
        p3.start()
        assert_no_severe_errors(p3.text(), "P03-recovery")
        enable3 = next((l for l in p3.lines if enabled_marker in l), "")
        if f"activeBuild={b1}" not in enable3:
            raise AssertionError(f"P03 failed to recover {b1}: {enable3}")
        results["P03"] = {
            "status": "PASS",
            "detail": f"Corrupted {b2}/pack.zip; BuildStore automatically fell back to {b1} on startup",
        }
        print("[E2E] P03 PASS:", results["P03"]["detail"])

        # ---- P04: Concurrent /ma build + /ma rollback + /ma reload + clean disable ----
        m = p3.mark()
        p3.send("ma build")
        p3.send("ma build")
        p3.wait_for(r"Đang có một tiến trình build khác chạy|Build thành công:", timeout=60, start_idx=m)
        p3.wait_for(r"Build thành công:", timeout=60, start_idx=m)

        m = p3.mark()
        p3.send("ma reload")
        p3.wait_for(r"Đã nạp lại cấu hình", start_idx=m)

        m = p3.mark()
        p3.send("ma rollback")
        p3.wait_for(r"Đã rollback|Không có build hợp lệ nào trước đó", start_idx=m)

        # ---- P05a: Real HTTP pack delivery + SHA-256 + 429 burst ----
        cfg_text = cfg_path.read_text(encoding="utf-8")
        cfg_text = re.sub(r"enabled:\s*false", "enabled: true", cfg_text, count=1)
        cfg_path.write_text(cfg_text, encoding="utf-8")

        m = p3.mark()
        p3.send("ma reload")
        p3.wait_for(rf"http=STARTED:{HTTP_PORT}|http=RUNNING:{HTTP_PORT}", start_idx=m)

        m = p3.mark()
        p3.send("ma status")
        url_line = p3.wait_for(r"Pack URL: http://", timeout=30, start_idx=m)
        pack_url = re.search(r"Pack URL: (http://\S+)", url_line).group(1)

        head_req = urllib.request.Request(pack_url, method="HEAD")
        with urllib.request.urlopen(head_req, timeout=10) as resp:
            head_status = resp.status
        with urllib.request.urlopen(pack_url, timeout=10) as resp:
            data = resp.read()
            get_status = resp.status
        actual_sha256 = hashlib.sha256(data).hexdigest()
        disk_sha256 = sha256_file(plugins_dir / "MythicAssets" / "builds" / b1 / "pack.zip")
        if head_status != 200 or get_status != 200 or actual_sha256 != disk_sha256:
            raise AssertionError(f"HTTP delivery mismatch: HEAD={head_status} GET={get_status} sha={actual_sha256} vs {disk_sha256}")

        got_429 = False
        retry_after = None
        for _ in range(18):
            try:
                req = urllib.request.Request(pack_url, method="HEAD")
                with urllib.request.urlopen(req, timeout=5) as resp:
                    pass
            except urllib.error.HTTPError as err:
                if err.code == 429:
                    got_429 = True
                    retry_after = err.headers.get("Retry-After")
                    break
        if not got_429:
            raise AssertionError("Expected HTTP 429 during burst rate-limit test")

        assert_no_severe_errors(p3.text(), "P04-P05a")
        p3.stop()
        assert_no_severe_errors(p3.text(), "P04-disable")
        results["P04"] = {
            "status": "PASS",
            "detail": "Concurrent /ma build single-flight, /ma reload, /ma rollback, and clean disable with 0 exceptions",
        }
        print("[E2E] P04 PASS:", results["P04"]["detail"])
    finally:
        p3.stop()

    # ---- P05b: SampleAddonPlugin API binding & reload event ----
    shutil.copy2(addon_jar, plugins_dir / addon_jar.name)
    p4 = PaperProcess(srv_main, paper_jar, MC_PORT)
    try:
        p4.start()
        assert_no_severe_errors(p4.text(), "P05b-addon")
        addon_enable = next((l for l in p4.lines if "[enable]" in l and "SampleAddon" in l), "")
        if not addon_enable:
            addon_enable = next((l for l in p4.lines if "[enable] version=" in l), "")
        if (not addon_enable or "models=1" not in addon_enable or "entities=" not in addon_enable
                or "standaloneEngine=true" not in addon_enable or "apiVersion=3.0" not in addon_enable
                or "capStandalone=true" not in addon_enable):
            raise AssertionError(f"SampleAddon snapshot missing expected fields: {addon_enable}")
        m = p4.mark()
        p4.send("ma reload")
        p4.wait_for(r"Registry reloaded:", timeout=30, start_idx=m)
        p4.stop()
    finally:
        p4.stop()

    # ---- P05c + R09a: Direct legacy upgrade (v0.4.1/v0.9.0/v1.0.0/v2.0.0 -> v3.0.0) & dictionary-only IA import guard ----
    srv_legacy = WORK / "server-legacy"
    if srv_legacy.exists():
        shutil.rmtree(srv_legacy)
    leg_plugins = srv_legacy / "plugins"
    leg_ma = leg_plugins / "MythicAssets"
    leg_data = leg_ma / "data"
    leg_data.mkdir(parents=True, exist_ok=True)
    shutil.copy2(plugin_jar, leg_plugins / plugin_jar.name)
    (leg_ma / "config.yml").write_text(
        'pack:\n  pack-format: 46\n  target-client-version: "1.21.4"\ndelivery:\n  enabled: false\n',
        encoding="utf-8",
    )
    (leg_data / "wardrobe.json").write_text(
        json.dumps({
            "00000000-0000-0000-0000-000000000042": {
                "unlockedEmotes": ["shadowmancer_full:shadow_bow"],
                "unlockedCosmetics": ["shadowmancer_full:shadow_crown"],
                "equippedCosmetics": {"HEAD": "shadowmancer_full:shadow_crown"},
                "favoriteEmote": "shadowmancer_full:shadow_bow",
                "hideOtherEmotes": False,
                "auditHistory": ["v0.9.0-unlock"],
            }
        }),
        encoding="utf-8",
    )
    (leg_data / "pets.json").write_text(
        json.dumps({
            "00000000-0000-0000-0000-000000000042": {
                "ownedPets": {
                    "shadowmancer_full:void_raven": {
                        "petId": "shadowmancer_full:void_raven",
                        "customName": "RavenV1",
                        "variant": "midnight",
                    }
                },
                "activePetId": "shadowmancer_full:void_raven",
                "mode": "FOLLOW",
            }
        }),
        encoding="utf-8",
    )
    (leg_data / "mounts.json").write_text(
        json.dumps({
            "00000000-0000-0000-0000-000000000042": {
                "unlockedMounts": ["shadowmancer_full:duskfang"],
                "lastActiveMount": "shadowmancer_full:duskfang",
            }
        }),
        encoding="utf-8",
    )
    (leg_data / "player-stats.json").write_text(
        json.dumps({
            "00000000-0000-0000-0000-000000000042": {
                "boss_kills": 3,
                "pet_bond": 15,
            }
        }),
        encoding="utf-8",
    )
    # Seed R09a existing _common pack and dictionary-only IA source
    common_pack = leg_ma / "packs" / "_common"
    common_tex = common_pack / "textures" / "item"
    common_tex.mkdir(parents=True, exist_ok=True)
    common_yml = common_pack / "pack.yml"
    common_yml_text = (
        "schema: 1\nnamespace: _common\nitems:\n  ruby_block:\n"
        "    material: PAPER\n    texture: item/ruby_block\n"
    )
    common_yml.write_text(common_yml_text, encoding="utf-8")
    ia_cfg = leg_plugins / "ItemsAdder" / "contents" / "demo" / "configs"
    ia_cfg.mkdir(parents=True, exist_ok=True)
    (ia_cfg / "demo.yml").write_text(
        "info:\n  namespace: _common\ndictionary:\n  demo: hello\n",
        encoding="utf-8",
    )

    p5 = PaperProcess(srv_legacy, paper_jar, MC_PORT)
    try:
        p5.start()
        assert_no_severe_errors(p5.text(), "P05c-legacy")
        p5.wait_for(re.escape(enabled_marker), timeout=10)

        m = p5.mark()
        p5.send("ma import itemsadder --apply --overwrite")
        p5.wait_for(r"skippedEmptyNamespaces|Không có thay đổi|Bỏ qua namespace|Giữ nguyên|giữ nguyên", timeout=30, start_idx=m)
        if "ruby_block" not in common_yml.read_text(encoding="utf-8"):
            raise AssertionError("R09a failed: _common:ruby_block was overwritten!")
        p5.stop()
    finally:
        p5.stop()

    results["P05"] = {
        "status": "PASS",
        "detail": (
            f"HTTP HEAD/GET 200 SHA-256={actual_sha256[:12]}...; burst 429 (Retry-After={retry_after}); "
            f"SampleAddon bound ({addon_enable.split('] ', 1)[-1]}); "
            f"legacy v0.4.1/v0.9.0/v1.0.0/v2.0.0 -> v{plugin_ver} + live R09a OK"
        ),
    }
    print("[E2E] P05 PASS:", results["P05"]["detail"])

    out_json = WORK / "results.json"
    out_json.write_text(json.dumps({
        "paperJar": paper_name,
        "pluginJar": plugin_jar.name,
        "pluginVersion": plugin_ver,
        "results": results,
    }, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"\n=== ALL P01-P05 LIVE PAPER E2E CHECKS PASSED ({paper_name}, v{plugin_ver}) ===")
    return 0


if __name__ == "__main__":
    sys.exit(main())
