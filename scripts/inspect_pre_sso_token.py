#!/usr/bin/env python3
"""Inspect Azure ID-token claims issued for the RST PRE application.

Runs on the intranet with Python 3.9+ and the standard library only.
It talks to Microsoft identity platform directly. It does not call the
PRE website, and it does not need a local hosts / nginx / rst-api setup.

PRE login uses the same Azure app as the deployed site, so optional claims
such as CCGID and roles match what rst-api reads from the ID token.

Usage:
  export AZURE_CLIENT_ID=...
  export AZURE_CLIENT_SECRET=...
  python3 inspect_pre_sso_token.py

  python3 inspect_pre_sso_token.py --env-file /path/to/.env
  python3 inspect_pre_sso_token.py --token '<id_token>'
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

TENANT_ID = "9d314297-75dc-4329-8f94-a66489b4b9bb"
PRE_CLIENT_ID = "fb521db3-8ef5-479f-893d-21156dc0f27b"
PRE_ORIGIN = "https://rightsizingtool-pre.cma-cgm.com"
SCOPE = "openid profile email"
RST_ROLE_PREFIX = "CMACGM_APP_RST_"
RST_ROLE_NAMES = {"USER", "LTH", "GOVERNANCE", "ADMIN"}
RST_TOKEN_SUFFIXES = {"DEV", "UAT"}
TIME_CLAIMS = {"exp", "iat", "nbf", "auth_time"}
HTTP_TIMEOUT_SEC = 20


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    try:
        if args.token:
            payload = decode_jwt(args.token)["payload"]
            print_report(payload, token_meta=None, source="pasted id_token")
            return 0

        config = load_config(args.env_file)
        token_response = acquire_token_device_code(config, open_browser=not args.no_browser)
        id_token = token_response.get("id_token")
        if not id_token:
            raise SystemExit("Azure AD 没有返回 id_token。")
        decoded = decode_jwt(str(id_token))
        print_report(
            decoded["payload"],
            token_meta=safe_token_meta(token_response),
            source="PRE Azure app device-code login",
            header=decoded["header"],
        )
        return 0
    except KeyboardInterrupt:
        print("\n已取消。", file=sys.stderr)
        return 130
    except urllib.error.URLError as ex:
        print(f"网络请求失败：{ex}", file=sys.stderr)
        print("请确认当前机器在内网，并能访问 login.microsoftonline.com。", file=sys.stderr)
        return 2


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="获取 RST PRE 应用 SSO ID token 中的声明数据。"
    )
    parser.add_argument(
        "--env-file",
        help="读取 AZURE_CLIENT_ID / AZURE_CLIENT_SECRET 的 env 文件。默认先看环境变量，再看当前目录和 rst-api/.env。",
    )
    parser.add_argument(
        "--token",
        help="只解码已有 ID token，不发起登录。",
    )
    parser.add_argument(
        "--no-browser",
        action="store_true",
        help="不自动打开浏览器，只打印设备码登录地址。",
    )
    return parser.parse_args(argv)


def load_config(env_file: str | None) -> dict[str, str]:
    values: dict[str, str] = {}
    for path in env_file_candidates(env_file):
        if path.is_file():
            values.update(read_env_file(path))
            break
    values.update({key: value for key, value in os.environ.items() if value})
    client_id = (values.get("AZURE_CLIENT_ID") or PRE_CLIENT_ID).strip()
    client_secret = (values.get("AZURE_CLIENT_SECRET") or "").strip()
    tenant_id = (values.get("AZURE_TENANT_ID") or TENANT_ID).strip()
    if not client_secret:
        raise SystemExit(
            "缺少 AZURE_CLIENT_SECRET。请在内网机器上导出 PRE 应用密钥，"
            "或通过 --env-file 传入。"
        )
    if client_id != PRE_CLIENT_ID:
        print(
            f"警告：当前 AZURE_CLIENT_ID={client_id}，不是 PRE 应用 {PRE_CLIENT_ID}。",
            file=sys.stderr,
        )
    return {
        "tenant_id": tenant_id,
        "client_id": client_id,
        "client_secret": client_secret,
    }


def env_file_candidates(env_file: str | None) -> list[Path]:
    if env_file:
        return [Path(env_file).expanduser()]
    script_dir = Path(__file__).resolve().parent
    return [
        Path.cwd() / ".env",
        script_dir.parent / ".env",
        script_dir / ".env",
    ]


def read_env_file(path: Path) -> dict[str, str]:
    parsed: dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        parsed[key.strip()] = value.strip().strip("'").strip('"')
    return parsed


def acquire_token_device_code(config: dict[str, str], open_browser: bool) -> dict[str, Any]:
    tenant = config["tenant_id"]
    device = post_form(
        f"https://login.microsoftonline.com/{tenant}/oauth2/v2.0/devicecode",
        {
            "client_id": config["client_id"],
            "scope": SCOPE,
        },
    )
    user_code = device.get("user_code")
    verify_uri = device.get("verification_uri") or "https://login.microsoft.com/device"
    message = device.get("message")
    if not user_code or not device.get("device_code"):
        raise SystemExit(f"申请设备码失败：{json.dumps(device, ensure_ascii=False)}")

    print("请在内网浏览器完成 PRE 应用登录。")
    print(f"PRE 站点：{PRE_ORIGIN}")
    print(f"打开：{verify_uri}")
    print(f"输入代码：{user_code}")
    if message:
        print(message)
    if open_browser:
        webbrowser.open(str(verify_uri))

    interval = max(int(device.get("interval") or 5), 1)
    expires_in = int(device.get("expires_in") or 900)
    deadline = time.time() + expires_in
    token_url = f"https://login.microsoftonline.com/{tenant}/oauth2/v2.0/token"
    while time.time() < deadline:
        time.sleep(interval)
        try:
            return post_form(
                token_url,
                {
                    "grant_type": "urn:ietf:params:oauth:grant-type:device_code",
                    "client_id": config["client_id"],
                    "client_secret": config["client_secret"],
                    "device_code": str(device["device_code"]),
                },
            )
        except AzureAuthError as ex:
            if ex.error == "authorization_pending":
                print("等待登录完成...")
                continue
            if ex.error == "slow_down":
                interval += 5
                continue
            raise SystemExit(f"登录失败：{ex.error}: {ex.description}") from ex
    raise SystemExit("登录超时，请重新运行脚本。")


class AzureAuthError(Exception):
    def __init__(self, error: str, description: str):
        super().__init__(f"{error}: {description}")
        self.error = error
        self.description = description


def post_form(url: str, form: dict[str, str]) -> dict[str, Any]:
    body = urllib.parse.urlencode(form).encode("utf-8")
    request = urllib.request.Request(
        url,
        data=body,
        method="POST",
        headers={
            "Content-Type": "application/x-www-form-urlencoded",
            "Accept": "application/json",
        },
    )
    context = ssl.create_default_context()
    try:
        with urllib.request.urlopen(request, timeout=HTTP_TIMEOUT_SEC, context=context) as response:
            payload = json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as ex:
        payload = read_error_payload(ex)
        error = str(payload.get("error") or f"http_{ex.code}")
        description = str(payload.get("error_description") or ex.reason)
        raise AzureAuthError(error, description) from ex
    if not isinstance(payload, dict):
        raise SystemExit("Azure AD 返回了无法解析的响应。")
    return payload


def read_error_payload(ex: urllib.error.HTTPError) -> dict[str, Any]:
    raw = ex.read().decode("utf-8", errors="replace")
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        return {"error": f"http_{ex.code}", "error_description": raw or str(ex.reason)}
    return payload if isinstance(payload, dict) else {"error": f"http_{ex.code}", "error_description": raw}


def decode_jwt(token: str) -> dict[str, Any]:
    parts = token.strip().split(".")
    if len(parts) != 3:
        raise SystemExit("这不是三段式 JWT。")
    return {
        "header": json.loads(b64url_decode(parts[0])),
        "payload": json.loads(b64url_decode(parts[1])),
    }


def b64url_decode(value: str) -> bytes:
    padding = "=" * (-len(value) % 4)
    return base64.urlsafe_b64decode(value + padding)


def safe_token_meta(token_response: dict[str, Any]) -> dict[str, Any]:
    keep = ("token_type", "scope", "expires_in", "ext_expires_in")
    return {key: token_response[key] for key in keep if key in token_response}


def print_report(
    payload: dict[str, Any],
    token_meta: dict[str, Any] | None,
    source: str,
    header: dict[str, Any] | None = None,
) -> None:
    print()
    print(f"来源：{source}")
    if token_meta:
        print("token 响应元数据：")
        print(json.dumps(token_meta, ensure_ascii=False, indent=2))
    if header:
        print("ID token header：")
        print(json.dumps(header, ensure_ascii=False, indent=2))

    print()
    print("RST 关心的字段：")
    summary = rst_summary(payload)
    print(json.dumps(summary, ensure_ascii=False, indent=2))

    print()
    print("ID token 全部声明：")
    print(json.dumps(decorate_times(payload), ensure_ascii=False, indent=2, default=str))


def rst_summary(payload: dict[str, Any]) -> dict[str, Any]:
    roles = payload.get("roles") or []
    if isinstance(roles, str):
        roles = [roles]
    parsed_roles = [parse_rst_role(str(role)) for role in roles]
    ccgid = first_non_blank(payload.get("CCGID"), payload.get("ccgid"))
    return {
        "CCGID": ccgid,
        "name": first_non_blank(payload.get("name"), payload.get("preferred_username")),
        "email": first_non_blank(payload.get("email"), payload.get("preferred_username")),
        "preferred_username": payload.get("preferred_username"),
        "roles": roles,
        "parsed_pre_roles": parsed_roles,
        "aud": payload.get("aud"),
        "iss": payload.get("iss"),
        "tid": payload.get("tid"),
        "oid": payload.get("oid"),
        "exp": format_unix(payload.get("exp")),
        "audience_matches_pre_app": payload.get("aud") == PRE_CLIENT_ID,
        "issuer_matches_tenant": payload.get("iss")
        == f"https://login.microsoftonline.com/{TENANT_ID}/v2.0",
    }


def parse_rst_role(raw: str) -> dict[str, Any]:
    value = raw.strip().upper()
    result: dict[str, Any] = {"raw": raw, "accepted_on_pre": False}
    if not value.startswith(RST_ROLE_PREFIX):
        result["reason"] = "不是 RST App Role"
        return result
    rest = value[len(RST_ROLE_PREFIX) :]
    if rest in RST_ROLE_NAMES:
        result.update({"name": rest, "token_marker": "PROD", "reason": "PRE 需要 _UAT 后缀"})
        return result
    split = rest.rfind("_")
    if split <= 0 or split == len(rest) - 1:
        result["reason"] = "无法解析"
        return result
    name = rest[:split]
    suffix = rest[split + 1 :]
    if name not in RST_ROLE_NAMES or suffix not in RST_TOKEN_SUFFIXES:
        result["reason"] = "不是已知 RST App Role"
        return result
    result.update(
        {
            "name": name,
            "token_marker": suffix,
            "accepted_on_pre": suffix == "UAT",
        }
    )
    if suffix != "UAT":
        result["reason"] = "PRE 只接受 _UAT 后缀"
    return result


def decorate_times(payload: dict[str, Any]) -> dict[str, Any]:
    decorated = dict(payload)
    for key in TIME_CLAIMS:
        if key in payload:
            decorated[f"{key}_iso"] = format_unix(payload.get(key))
    return decorated


def format_unix(value: Any) -> str | None:
    try:
        timestamp = int(value)
    except (TypeError, ValueError):
        return None
    return datetime.fromtimestamp(timestamp, tz=timezone.utc).isoformat()


def first_non_blank(*values: Any) -> str | None:
    for value in values:
        if value is None:
            continue
        text = str(value).strip()
        if text:
            return text
    return None


if __name__ == "__main__":
    sys.exit(main())
