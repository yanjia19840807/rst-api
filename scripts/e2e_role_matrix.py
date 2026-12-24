#!/usr/bin/env python3
"""Local role × center API smoke matrix for Timesheet vs MyHR+SKPI."""

from __future__ import annotations

import json
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

API = "http://localhost:8080"


def call(label: str, path: str, headers: dict[str, str]) -> tuple[int, Any]:
    req = urllib.request.Request(API + path, headers=headers, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            raw = resp.read()
            code = resp.status
            ctype = resp.headers.get("Content-Type", "")
    except urllib.error.HTTPError as ex:
        raw = ex.read()
        code = ex.code
        ctype = ex.headers.get("Content-Type", "")
    body: Any
    if "json" in ctype or raw[:1] in (b"{", b"["):
        try:
            body = json.loads(raw.decode())
        except Exception:
            body = raw[:200]
    else:
        body = f"<binary {len(raw)} bytes>"
    summary(label, code, body)
    return code, body


def summary(label: str, code: int, body: Any) -> None:
    bits = [f"{code}", label]
    if isinstance(body, dict):
        for k in (
            "ccgid",
            "center",
            "sourceMode",
            "roles",
            "scopes",
            "detail",
            "processInScope",
            "emptyReason",
            "total",
            "title",
        ):
            if k in body:
                bits.append(f"{k}={body[k]}")
        if "agents" in body:
            bits.append(f"agents={len(body['agents'])}")
        if "exercises" in body:
            bits.append(f"exercises={len(body['exercises'])}")
        if "items" in body:
            bits.append(f"items={len(body['items'])} total={body.get('total')}")
        align = body.get("alignment")
        if isinstance(align, dict):
            bits.append(
                "align="
                f"{align.get('sourceMode')}/drift={align.get('structuralDrift')}"
                f"/oos={align.get('outOfScope')}"
            )
        if "teamSetup" in body:
            bits.append(f"teamSetup={'yes' if body.get('teamSetup') else 'no'}")
    elif isinstance(body, list):
        bits.append(f"list={len(body)}")
        if body and isinstance(body[0], dict) and "id" in body[0]:
            bits.append(f"first={body[0].get('id') or body[0].get('name')}")
    else:
        bits.append(str(body)[:120])
    print(" | ".join(bits))


def h(ccgid: str, role: str, center: str) -> dict[str, str]:
    return {
        "X-Dev-Ccgid": ccgid,
        "X-Dev-Role": role,
        "X-Dev-Center": center,
    }


def main() -> None:
    cn_sup = h("S00823982", "SUPERVISOR", "GBS CHINA")
    cn_agt = h("S00665362", "AGENT", "GBS CHINA")
    in_sup = h("S01029104", "SUPERVISOR", "GBS INDIA")
    in_agt = h("S01304979", "AGENT", "GBS INDIA")
    admin = h("S00813982", "ADMIN", "GBS CHINA")
    lth = h("S00813982", "LOCAL_TRANSFORMATION_HEAD", "GBS CHINA")
    dh = h("S00813982", "DOMAIN_HEAD", "GBS CHINA")
    gov = h("S00813982", "GOVERNANCE", "GBS CHINA")

    tk_cn = "07a38be5-b94d-49db-ad48-9c0e27020f57"
    tk_in = "43d4babd-c239-4ba8-b210-b960a792e08f"

    print("==== TIMESHEET GBS CHINA ====")
    call("cn_sup_me", "/api/v1/me", cn_sup)
    call("cn_sup_managed", "/api/v1/toolkits/managed?page=1&pageSize=5", cn_sup)
    call("cn_sup_detail", f"/api/v1/toolkits/{tk_cn}", cn_sup)
    call("cn_sup_latest", f"/api/v1/toolkits/{tk_cn}/latest-state", cn_sup)
    call(
        "cn_sup_agents",
        "/api/v1/toolkits/scope-agents?center=GBS%20CHINA&supervisorPositionId=184036&pl3Code=362",
        cn_sup,
    )
    call("cn_sup_hierarchy", "/api/v1/timesheet/toolkit-hierarchy", cn_sup)
    call(
        "cn_sup_export",
        f"/api/v1/toolkits/{tk_cn}/export?sections=toolkit&sections=teamSetup",
        cn_sup,
    )
    call("cn_agt_me", "/api/v1/me", cn_agt)
    call("cn_agt_toolkits", "/api/v1/toolkits", cn_agt)
    call("cn_agt_detail", f"/api/v1/toolkits/{tk_cn}", cn_agt)
    call("cn_agt_latest", f"/api/v1/toolkits/{tk_cn}/latest-state", cn_agt)
    call("cn_agt_tms", "/api/v1/tms/sessions?page=1&pageSize=5", cn_agt)

    print("==== MYHR_SKPI GBS INDIA ====")
    call("in_sup_me", "/api/v1/me", in_sup)
    call("in_sup_managed", "/api/v1/toolkits/managed?page=1&pageSize=5", in_sup)
    call("in_sup_detail", f"/api/v1/toolkits/{tk_in}", in_sup)
    call("in_sup_latest", f"/api/v1/toolkits/{tk_in}/latest-state", in_sup)
    call(
        "in_sup_agents",
        "/api/v1/toolkits/scope-agents?center=GBS%20INDIA&supervisorPositionId=271594&pl3Code=950",
        in_sup,
    )
    call(
        "in_sup_bad_pl3",
        "/api/v1/toolkits/scope-agents?center=GBS%20INDIA&supervisorPositionId=271594&pl3Code=NOPE",
        in_sup,
    )
    call("in_sup_hierarchy", "/api/v1/timesheet/toolkit-hierarchy", in_sup)
    call("in_agt_me", "/api/v1/me", in_agt)
    call("in_agt_toolkits", "/api/v1/toolkits", in_agt)
    call("in_agt_detail", f"/api/v1/toolkits/{tk_in}", in_agt)
    call("in_agt_china_tk", f"/api/v1/toolkits/{tk_cn}", in_agt)

    print("==== OTHER ROLES ====")
    for name, hdr in [
        ("admin", admin),
        ("lth", lth),
        ("dh", dh),
        ("gov", gov),
    ]:
        call(f"{name}_me", "/api/v1/me", hdr)

    for path in [
        "/api/v1/source-data/centers",
        "/api/v1/source-data/center-sources",
        "/api/v1/toolkits/managed?page=1&pageSize=3",
        "/api/v1/approvals?page=1&pageSize=3",
        "/api/v1/workflow/inbox?page=1&pageSize=3",
        "/api/v1/exercises?page=1&pageSize=3",
    ]:
        call(f"admin {path}", path, admin)
        call(f"lth {path}", path, lth)
        call(f"dh {path}", path, dh)
        call(f"gov {path}", path, gov)


if __name__ == "__main__":
    main()
