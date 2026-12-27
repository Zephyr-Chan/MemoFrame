# 本机联调入口。启动社群服务并管理用于好友访问的临时隧道。
"""Share an isolated MemoFrame demo for the lifetime of this console."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import threading
import time
from urllib.request import urlopen

from community import Service

ROOT = Path(__file__).resolve().parent
VERSION = "2026.12.2"
SHA256 = "6957105acaf646bd45a85f651057bde93738a7124dc41d6324f8abfe530a7264"
URL = f"https://github.com/cloudflare/cloudflared/releases/download/{VERSION}/cloudflared-windows-amd64.exe"


def connector():
    """找到用于好友联调的本机连接程序，缺失时按脚本配置准备工具。"""
    folder = ROOT / ".tools"
    folder.mkdir(exist_ok=True)
    exe = folder / f"cloudflared-{VERSION}.exe"
    if not exe.exists():
        print("首次启动，正在下载 Cloudflare 官方连接工具…", flush=True)
        with tempfile.TemporaryDirectory(dir=folder) as temp:
            download = Path(temp) / "download"
            with urlopen(URL, timeout=60) as response, download.open("wb") as output:
                shutil.copyfileobj(response, output)
            verify(download)
            download.replace(exe)
    verify(exe)
    return exe


def verify(path):
    """对照脚本记录的发布信息检查本机联调工具文件是否匹配。"""
    with path.open("rb") as source:
        if hashlib.file_digest(source, "sha256").hexdigest() != SHA256:
            raise RuntimeError("工具校验失败，请检查下载来源和版本。")


def healthy(address):
    """请求健康接口，只有本机服务可以正常响应后才继续建立连接。"""
    try:
        with urlopen(address + "/v1/health", timeout=4) as response:
            return json.load(response).get("ok") is True
    except (OSError, ValueError, AttributeError):
        return False


def share(exe, address):
    """启动临时分享进程，从输出中读取这次分配的入口地址并管理连接生命周期。"""
    with tempfile.TemporaryDirectory() as temp:
        log = Path(temp) / "connection.log"
        with log.open("wb") as output:
            process = subprocess.Popen(
                [exe, "tunnel", "--no-autoupdate", "--no-chunked-encoding", "--url", address],
                stdout=output, stderr=subprocess.STDOUT,
            )
        try:
            deadline = time.monotonic() + 90
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError("连接已退出，请检查网络或已有 Cloudflare 配置。")
                match = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com\b", log.read_text(errors="replace"))
                if match and healthy(match.group()):
                    print("\n两部手机都填这个服务器地址\n\n    " + match.group())
                    print("\n社群 → 登录与好友 → 检查服务器连接。请保持电脑开机。")
                    input("按回车结束公网演示。")
                    return
                time.sleep(1)
            raise RuntimeError("90 秒内未连通，请换网络重试或使用本地演示。")
        finally:
            if process.poll() is None:
                process.terminate()
            process.wait()


def main():
    """确认本机服务和分享工具已经就绪，再让临时连接对外提供这次联调入口。"""
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="仅检查本机，不开启公网访问")
    args = parser.parse_args()
    if not args.check:
        print("开启后，知道网址的人可以访问社群和注册。请只用测试账号和样片。")
        print("演示数据保存在本机独立的 share.sqlite3，重开后网址会变。")
        if input("按 Y 再回车开启临时公网访问，其他键取消。").strip().lower() != "y":
            return
    exe = connector()
    subprocess.run([exe, "--version"], check=True, timeout=10)
    with tempfile.TemporaryDirectory() as temp:
        database = Path(temp) / "check.sqlite3" if args.check else ROOT / "share.sqlite3"
        with Service(("127.0.0.1", 0), str(database)) as service:
            address = f"http://127.0.0.1:{service.server_port}"
            threading.Thread(target=service.serve_forever, daemon=True).start()
            try:
                if not healthy(address):
                    raise RuntimeError("本机社群服务检查失败。")
                if args.check:
                    print("连接工具与本机社群检查通过。公网连接已关闭。")
                    return
                print("正在连接 Cloudflare，最多约 90 秒…")
                share(exe, address)
            finally:
                service.shutdown()


if __name__ == "__main__":
    try:
        main()
    except (KeyboardInterrupt, EOFError):
        print("已结束。")
    except (OSError, RuntimeError, subprocess.SubprocessError) as error:
        raise SystemExit(f"启动失败，{error}")
