"""独立本机回执服务。仅接受固定协议，原子保留事件摘要，不模拟 ERP 或写业务表。"""
import argparse
import hashlib
import hmac
import os
from pathlib import Path
import time
import uuid
from http.server import BaseHTTPRequestHandler, HTTPServer


def canonical(value):
    """标识只允许标准 UUID 格式，禁止路径或其他非协议输入。"""
    return str(uuid.UUID(value)) == value


class Handler(BaseHTTPRequestHandler):
    """单写者接收端。禁止记录正文、密钥、签名及单据标识。"""
    def log_message(self, *args):
        pass

    def setup(self):
        super().setup()
        self.connection.settimeout(3)

    def do_POST(self):
        """校验时间窗、随机数和租户，拒绝同键异参，落盘后才返回签名确认。"""
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 512 or self.headers.get("Transfer-Encoding"):
                raise ValueError()
            body = self.rfile.read(size)
            version, action, tenant, event, subject, stamp, nonce = body.decode("ascii").split("|")
            key = config.credential.read_bytes()
            if (len(key) != 32 or version != "v1" or action not in ("submit", "status")
                    or self.path != "/receipt/v1/" + action or tenant != config.tenant
                    or not all(canonical(v) for v in (event, subject, nonce))
                    or abs(int(time.time() * 1000) - int(stamp)) > 30000
                    or not hmac.compare_digest(hmac.digest(key, body, "sha256").hex(), self.headers.get("X-Signature", ""))):
                raise ValueError()
            # 随机数保留超过协议时间窗，接收端重启后仍拒绝相同报文。
            now = time.time()
            for old in state.glob("nonce-*"):
                if now - old.stat().st_mtime > 90:
                    old.unlink(missing_ok=True)
            with (state / ("nonce-" + nonce)).open("xb") as stream:
                stream.flush()
                os.fsync(stream.fileno())
            receipt = state / ("ack-" + event)
            digest = hashlib.sha256((tenant + "|" + event + "|" + subject).encode("ascii")).digest()
            if action == "submit" and not receipt.exists():
                temp = state / ("pending-" + nonce)
                with temp.open("xb") as stream:
                    stream.write(digest)
                    stream.flush()
                    os.fsync(stream.fileno())
                os.replace(temp, receipt)
            if receipt.exists() and not hmac.compare_digest(receipt.read_bytes(), digest):
                raise ValueError()
            result = b"DONE" if receipt.exists() else b"ABSENT"
            signature = hmac.digest(key, b"ack|" + body + b"|" + result, "sha256").hex()
            self.send_response(200)
            self.send_header("X-Receipt", signature)
            self.send_header("Content-Length", str(len(result)))
            self.end_headers()
            self.wfile.write(result)
        except (ValueError, OSError, TypeError):
            self.send_error(403)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tenant", required=True, help="唯一允许的本地租户 UUID，无默认值")
    parser.add_argument("--credential", required=True, type=Path, help="专用密钥文件绝对路径，无默认值")
    parser.add_argument("--state", required=True, type=Path, help="接收端专用持久目录绝对路径，无默认值")
    parser.add_argument("--port", type=int, default=18971, help="本机回环端口，默认 18971")
    config = parser.parse_args()
    if (not canonical(config.tenant) or not uuid.UUID(config.tenant).int or not 1024 <= config.port <= 65535
            or not config.credential.is_absolute() or config.credential.is_symlink()
            or not config.state.is_absolute() or config.state.is_symlink()
            or config.credential.stat().st_size != 32):
        parser.error("连接参数无效")
    state = config.state / config.tenant
    state.mkdir(exist_ok=True, mode=0o700)
    if state.is_symlink():
        parser.error("接收端目录无效")
    with HTTPServer(("127.0.0.1", config.port), Handler) as server:
        server.serve_forever()
