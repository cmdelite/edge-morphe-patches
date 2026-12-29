from __future__ import annotations

import collections
import datetime
import hashlib
import html
import pathlib
import re

BASE = pathlib.Path(__file__).resolve().parent
RAW = BASE / "raw"
DOCS = BASE / "docs"
OUT = BASE
OUT.mkdir(parents=True, exist_ok=True)

DOMAIN_RE = re.compile(r"^(?=.{1,253}$)(?:[a-z0-9_](?:[a-z0-9_-]{0,61}[a-z0-9_])?\.)+[a-z0-9_](?:[a-z0-9_-]{0,61}[a-z0-9_])?$")


def normalize(raw: str) -> str | None:
    s = raw.strip().lower().rstrip(".")
    if s.startswith("||"):
        s = s[2:]
    if s.startswith("@@"):
        s = s[2:]
    if s.startswith("."):
        s = s[1:]
    if s.endswith("^"):
        s = s[:-1]
    if not s or "*" in s or "/" in s:
        return None
    if not DOMAIN_RE.fullmatch(s):
        return None
    return s


def load_plain(path: pathlib.Path, hosts: bool = False) -> set[str]:
    out = set()
    for line in path.read_text(encoding="utf-8-sig", errors="replace").splitlines():
        s = line.strip()
        if not s or s[0] in "#!":
            continue
        if hosts:
            if not (s.startswith("0.0.0.0") or s.startswith("127.0.0.1")):
                continue
            parts = s.split()
            if len(parts) < 2:
                continue
            s = parts[1]
        d = normalize(s)
        if d:
            out.add(d)
    return out


def load_adblock_blocks(path: pathlib.Path) -> set[str]:
    out = set()
    for line in path.read_text(encoding="utf-8-sig", errors="replace").splitlines():
        s = line.strip()
        if not s.startswith("||") or s.startswith("@@") or "[$" in s or "$" in s:
            continue
        m = re.fullmatch(r"\|\|([a-z0-9_.-]+)\^", s, re.I)
        if m:
            d = normalize(m.group(1))
            if d:
                out.add(d)
    return out


# High-confidence Edge telemetry, attribution, experimentation and rewards endpoints.
# These override the functional allowlist: blocking them is the whole point of an
# Edge-focused list, and none of them is required for browsing, search or sync.
EDGE_TELEMETRY_HARD_DENY = {
    # Adjust attribution SDK endpoints used by com.microsoft.edge.adjust.
    "app.adjust.com",
    "gdpr.adjust.com",
    "ssrv.adjust.com",
    "subscription.adjust.com",
    "app.adjust.io",
    "gdpr.adjust.io",
    "ssrv.adjust.io",
    "subscription.adjust.io",
    # Microsoft telemetry and crash/analytics endpoints.
    "mobile.events.data.microsoft.com",
    "vortex.data.microsoft.com",
    "self.events.data.microsoft.com",
    "telemetry.microsoft.com",
    "watson.telemetry.microsoft.com",
    "browser.events.data.msn.com",
    "in.appcenter.ms",
    # MSN feed / rewards content.
    "assets.msn.com",
    "api.msn.com",
    "ntp.msn.com",
    "rewards.bing.com",
    "prod.rewardsplatform.microsoft.com",
    # Edge remote experimentation/configuration and online services hub.
    "config.edge.skype.com",
    "edgeservices.bing.com",
}


def sources() -> tuple[dict[str, set[str]], list[tuple[str, str, str]]]:
    block_sources = {
        "edge-telemetry-hard-deny": set(EDGE_TELEMETRY_HARD_DENY),
        "privacyfilters-nomicrosoft": load_plain(RAW / "privacyfilters__domains_nomicrosoft.txt"),
        "hagezi-microsoft": load_adblock_blocks(RAW / "hagezi__native_winoffice.txt"),
        "winkler-bsi": load_plain(RAW / "winkler__ms-win10-telemetry-blocklist.txt"),
        "pschneider-bsi": load_plain(RAW / "pschneider__msft_telemetry_bsi.txt"),
        "kevle": load_plain(RAW / "kevle__windowsblock.txt"),
        "gist-ms-tracking": load_plain(RAW / "gist__ms_tracking_domains_blocklist.txt"),
        "windowsspyblocker-spy": load_plain(RAW / "wsp__hosts_spy.txt", hosts=True),
        "windowsspyblocker-extra": load_plain(RAW / "wsp__hosts_extra.txt", hosts=True),
    }
    # Lite/Proper/No-Microsoft: No-Microsoft is a strict superset of Proper, which is a
    # strict superset of Lite. Use No-Microsoft as the union of the three privacyfilters tiers.
    assert block_sources["privacyfilters-nomicrosoft"] >= load_plain(RAW / "privacyfilters__domains.txt")
    assert block_sources["privacyfilters-nomicrosoft"] >= load_plain(RAW / "privacyfilters__domains_lite.txt")
    return block_sources, [
        ("Edge telemetry/attribution/rewards hard-deny set (Edge 159 static analysis + Adjust SDK endpoints)", "local: EDGE_TELEMETRY_HARD_DENY in build_master.py"),
        ("HaGeZi Microsoft native tracker list", "https://github.com/hagezi/dns-blocklists/blob/main/adblock/native.winoffice.txt"),
        ("privacyfilters Microsoft Blocker (No Microsoft superset; Proper and Lite reviewed)", "https://github.com/privacyfilters/Microsoft-Blocker"),
        ("winkler-winsen BSI Windows 10 telemetry blocklist", "https://github.com/winkler-winsen/microsoft-telemetry-blocklist-BSI-"),
        ("pschneider1968 BSI Microsoft telemetry blocklist", "https://github.com/pschneider1968/pihole-bl-msft-telemetry-bsi"),
        ("crazy-max WindowsSpyBlocker (hosts: spy + extra)", "https://github.com/crazy-max/WindowsSpyBlocker"),
        ("kevle1 Windows telemetry blocklist", "https://github.com/kevle1/windows-telemetry-blocklist"),
        ("tildebyte Microsoft Windows 10 tracking domains gist", "https://gist.github.com/tildebyte/b70ea62e38832197c07ac046899f25c8"),
        ("Microsoft Edge endpoint allowlist (functional exceptions)", "https://learn.microsoft.com/en-us/deployedge/microsoft-edge-security-endpoints"),
        ("Microsoft Windows privacy endpoints (reference/validation)", "https://learn.microsoft.com/en-us/windows/privacy/manage-windows-endpoints"),
    ]


def edge_endpoint_domains() -> dict[str, set[str]]:
    p = DOCS / "edge-security-endpoints.html"
    h = p.read_text(encoding="utf-8", errors="replace")
    h = h[h.find("Domain URLs to allow"):h.find("See also")]
    parts = re.split(r"<h([34])[^>]*>(.*?)</h\1>", h, flags=re.S)
    section = "Intro"
    out: dict[str, set[str]] = collections.defaultdict(set)
    for i in range(1, len(parts), 3):
        level = parts[i]
        title = html.unescape(re.sub(r"<[^>]+>", "", parts[i + 1])).strip()
        body = parts[i + 2]
        if level == "3":
            section = title
        for code in re.findall(r"<code>(.*?)</code>", body, re.S):
            value = html.unescape(re.sub(r"<[^>]+>", "", code)).strip()
            for url in re.split(r"\s+", value):
                m = re.match(r"^(?:https?|wss?)://([^/]+)", url, re.I)
                if not m:
                    continue
                host = m.group(1).lower().split(":")[0]
                if host.startswith("*."):
                    host = host[2:]
                d = normalize(host)
                if d:
                    out[section].add(d)
    return out


def ancestors(domain: str):
    parts = domain.split(".")
    for i in range(1, len(parts) - 1):
        yield ".".join(parts[i:])


def main() -> None:
    block_sources, provenance = sources()
    edge_domains_by_section = edge_endpoint_domains()
    edge_allow = set().union(*edge_domains_by_section.values())
    # External identity providers listed by the Edge doc are not Microsoft domains and
    # are never in the block sources; keep only Microsoft-related suffixes for the
    # master allow set to avoid unrelated exceptions.
    external_identity = ("appleid.apple.com", "accounts.google.com", "googleapis.com")
    edge_allow = {d for d in edge_allow if not d.endswith(external_identity)}

    lite_allow = load_plain(RAW / "privacyfilters__whitelist_domains_lite.txt")
    proper_allow = load_plain(RAW / "privacyfilters__whitelist_domains_proper.txt")
    nomicrosoft_allow = load_plain(RAW / "privacyfilters__whitelist_domains_nomicrosoft.txt")
    # Lite is the broadest privacyfilters whitelist; all other tiers are subsets of it.
    assert lite_allow >= proper_allow >= nomicrosoft_allow
    allow_all = set(lite_allow) | edge_allow

    raw_union = set().union(*block_sources.values())
    update_list = load_plain(RAW / "wsp__hosts_update.txt", hosts=True)

    # The Edge-specific hard-deny set overrides every allow source, including the
    # privacyfilters Lite whitelist and the official Edge endpoint allowlist.
    # Drop every allow entry that equals, contains or is contained by a hard-deny domain:
    # a broader allow exception (for example visualstudio.com) would neutralize the
    # specific hard deny (dc.services.visualstudio.com).
    allow_all = {
        a for a in allow_all
        if not any(
            a == d or a.endswith("." + d) or d.endswith("." + a)
            for d in EDGE_TELEMETRY_HARD_DENY
        )
    }

    # An allowed domain always wins over a block rule at the same or a lower level.
    # Drop any blocked domain that is equal to or below an allowed domain.
    allow_roots_for_membership = {a for a in allow_all if not any(anc in allow_all for anc in ancestors(a))}
    effective_blocks = {b for b in raw_union if not (b in allow_all or any(anc in allow_all for anc in ancestors(b)))}
    effective_blocks -= update_list

    # Reduce block rules to the shortest blocked suffix; longer rules are redundant.
    block_roots = {b for b in effective_blocks if not any(anc in effective_blocks for anc in ancestors(b))}

    # An allow rule is needed only where it carves a hole out of a blocking suffix.
    # Topmost allow roots cover all their descendants.
    allow_exceptions = {
        a for a in allow_roots_for_membership
        if any(anc in effective_blocks for anc in ancestors(a))
    }

    # Verify no allow exception is neutralized by a more specific block rule.
    for b in effective_blocks:
        if b in allow_all or any(anc in allow_all for anc in ancestors(b)):
            raise AssertionError(f"conflict: {b} is blocked but allowed")
    for a in allow_exceptions:
        if any(anc in effective_blocks for anc in [a, *ancestors(a)]):
            continue
        raise AssertionError(f"unnecessary allow exception: {a}")

    today = datetime.date.today().isoformat()
    source_lines = [f"! Source: {name} - {url}" for name, url in provenance]
    source_stats = [
        "! Raw source contribution (before dedupe/allow filtering):",
        *[f"!   {name}: {len(domains)} domains" for name, domains in block_sources.items()],
        f"!   pschneider1968 blacklist_exact.txt + unrelated third-party whitelist: not Microsoft telemetry; excluded",
        f"!   WindowsSpyBlocker hosts/update ({len(update_list)} domains): excluded from master to keep Windows Update usable",
        f"!   hagezi share/microsoft.txt: known-issues reference, not a blocklist; not imported",
        f"! Raw union: {len(raw_union)} domains; excluded as blocked descendants of allowlisted services: {len(raw_union - effective_blocks)}",
        f"! Effective blocked domains: {len(effective_blocks)}; minimal blocking suffix rules: {len(block_roots)}",
        f"! Edge telemetry hard-deny overrides (always blocked): {len(EDGE_TELEMETRY_HARD_DENY)}",
        f"! Functional allow domains: {len(allow_all)} ({len(lite_allow)} privacyfilters Lite/Proper/No-Microsoft service exceptions + {len(allow_all - lite_allow)} Edge core endpoints added); minimal exception rules: {len(allow_exceptions)}",
        f"! Edge doc endpoints parsed: {sum(len(v) for v in edge_domains_by_section.values())} URLs/domains across {len(edge_domains_by_section)} sections",
    ]

    abp = [
        "[Adblock Plus 2.0]",
        "! Title: Microsoft & Edge Master Blocklist",
        "! Description: Deduplicated Microsoft/Edge telemetry, tracking, advertising and telemetry-adjacent domain blocklist merged from the referenced sources, with functional allow exceptions for Edge endpoints and mainstream Microsoft services.",
        "! Homepage: https://github.com/cmdelite/edge-morphe-patches/tree/main/filterlist",
        f"! Last modified: {today}",
        "! Expires: 1 day",
        "! Version: 2026.12.29",
        "! Syntax: Adblock / DNS (uBlock Origin, AdGuard, AdGuard Home, Brave Shields)",
        "! License: mixed; respect each upstream source license",
        "!",
        "! Usage: import this file as a custom filter list in uBlock Origin, AdGuard/AdGuard Home, or Brave Shields.",
        "!         This is a DNS/domain-level list. It blocks whole hostnames and cannot exempt individual paths.",
        "!         The allow rules below keep official Edge endpoints and privacyfilters Lite services usable;",
        "!         stricter variants can be made by removing the allow section.",
        *source_lines,
        *source_stats,
        "!",
        "! ==== BLOCKING RULES ====",
        *[f"||{d}^" for d in sorted(block_roots)],
        "!",
        "! ==== FUNCTIONAL ALLOW EXCEPTIONS ====",
        *[f"@@||{d}^" for d in sorted(allow_exceptions)],
        "",
    ]
    (OUT / "microsoft-edge-master-blocklist.txt").write_text("\n".join(abp), encoding="utf-8", newline="\n")

    domains_lines = [
        "! Title: Microsoft & Edge Master Blocklist - Domains",
        f"! Last modified: {today}",
        f"! Version: 2026.12.29",
        "! Syntax: domains (exact hostnames; use with a blocker that applies suffix/subdomain matching)",
        f"! Number of entries: {len(effective_blocks)}",
        "! Functional allows are NOT represented in this plain-domain file; import allowlist-domains.txt separately.",
        *source_lines,
        "!",
        *sorted(effective_blocks),
        "",
    ]
    (OUT / "microsoft-edge-master-domains.txt").write_text("\n".join(domains_lines), encoding="utf-8", newline="\n")

    hosts_lines = [
        "# Title: Microsoft & Edge Master Blocklist - Hosts",
        f"# Last modified: {today}",
        "# Version: 2026.12.29",
        f"# Number of entries: {len(effective_blocks)}",
        "# Functional allows are NOT represented in this hosts file; see allowlist-domains.txt.",
        *[f"# {name}: {url}" for name, url in provenance],
        "#",
        *[f"0.0.0.0 {d}" for d in sorted(effective_blocks)],
        "",
    ]
    (OUT / "microsoft-edge-master-hosts.txt").write_text("\n".join(hosts_lines), encoding="utf-8", newline="\n")

    allow_lines = [
        "# Title: Microsoft & Edge Master Blocklist - Functional Allowlist",
        f"# Last modified: {today}",
        f"# Version: 2026.12.29",
        f"# Number of entries: {len(allow_all)}",
        "#",
        "# Includes privacyfilters Lite whitelist (Windows Update, Defender, Store, Office/Outlook,",
        "# OneDrive, Teams, Xbox services, Edge extension store, .NET, LinkedIn, GitHub, etc.)",
        "# plus Microsoft Edge core endpoints from Microsoft Learn that are not already covered.",
        "#",
        "# Edge core endpoints added beyond the privacyfilters Lite whitelist:",
        *[f"#   {d}" for d in sorted(allow_all - lite_allow)],
        "#",
        *sorted(allow_all),
        "",
    ]
    (OUT / "microsoft-edge-allowlist-domains.txt").write_text("\n".join(allow_lines), encoding="utf-8", newline="\n")

    # Build metadata report
    per_source_new = {name: len(domains - set().union(*[v for k, v in block_sources.items() if k != name])) for name, domains in block_sources.items()}
    edge_extra = sorted(allow_all - lite_allow)
    report = f"""# Microsoft & Edge Master Blocklist

Generated on {today} from the sources in `microsoft-filterlists.txt` plus the explicit Edge telemetry hard-deny set.

## Files

| File | Purpose |
|---|---|
| `microsoft-edge-master-blocklist.txt` | **Main deliverable.** Adblock / DNS syntax for uBlock Origin, AdGuard/AdGuard Home and Brave Shields. Contains deduplicated `||domain^` block rules plus `@@||domain^` functional exceptions. |
| `microsoft-edge-master-domains.txt` | Plain domain list of all effective blocked hostnames (for AdGuard Home domains syntax, Adblock-lean, OPNsense, etc.). |
| `microsoft-edge-master-hosts.txt` | Hosts-file format (`0.0.0.0 domain`) of the same effective blocks. |
| `microsoft-edge-allowlist-domains.txt` | Full functional allowlist (privacyfilters Lite whitelist + additional Microsoft Edge core endpoints). |

## Summary

- Raw union before filtering: **{len(raw_union):,}** domains.
- Effective blocked domains after allowing services: **{len(effective_blocks):,}**.
- Minimal blocking suffix rules: **{len(block_roots):,}** (`||domain^` rules cover subdomains).
- Functional allow domains: **{len(allow_all):,}**; minimal adblock exception rules: **{len(allow_exceptions):,}**.
- Allowed domains that were also present in strict block sources: **{len(raw_union) - len(effective_blocks):,}** removed from effective blocks.

## Source coverage

| Source | Raw domains parsed | Unique-only contribution | Treatment |
|---|---:|---:|---|
| Edge telemetry hard-deny (explicit) | {len(EDGE_TELEMETRY_HARD_DENY)} | {per_source_new['edge-telemetry-hard-deny']:,} | Blocks Edge/Adjust telemetry, attribution, MSN feed/rewards, AppCenter telemetry and Edge experimentation endpoints even when they appear in allowlists. |\n| privacyfilters/Microsoft-Blocker | {len(block_sources['privacyfilters-nomicrosoft']):,} | {per_source_new['privacyfilters-nomicrosoft']:,} | No-Microsoft is a superset of Proper and Lite; use it as the privacyfilters union. |
| HaGeZi Microsoft native trackers | {len(block_sources['hagezi-microsoft']):,} | {per_source_new['hagezi-microsoft']:,} | Adblock rules parsed. |
| winkler-winsen BSI Windows 10 | {len(block_sources['winkler-bsi']):,} | {per_source_new['winkler-bsi']:,} | Plain domain list. |
| pschneider1968 BSI telemetry | {len(block_sources['pschneider-bsi']):,} | {per_source_new['pschneider-bsi']:,} | `msft_telemetry_bsi.txt` only; unrelated `blacklist_exact.txt` and third-party whitelist ignored. |
| kevle1 Windows telemetry | {len(block_sources['kevle']):,} | {per_source_new['kevle']:,} | Plain domain list. |
| tildebyte gist | {len(block_sources['gist-ms-tracking']):,} | {per_source_new['gist-ms-tracking']:,} | Plain domain list. |
| WindowsSpyBlocker `hosts/spy` | {len(block_sources['windowsspyblocker-spy']):,} | {per_source_new['windowsspyblocker-spy']:,} | Included. |
| WindowsSpyBlocker `hosts/extra` | {len(block_sources['windowsspyblocker-extra']):,} | {per_source_new['windowsspyblocker-extra']:,} | Included. |
| WindowsSpyBlocker `hosts/update` | {len(update_list):,} | 0 | **Excluded** from the default master: it blocks Windows Update. Kept out to preserve security updates. |
| HaGeZi `share/microsoft.txt` | — | — | Known-issues/allow-reference, not a blocklist; not imported. |
| Edge security endpoints doc | {len(edge_allow):,} | — | Parsed into functional allow exceptions. |
| Windows privacy endpoints doc | — | — | Reviewed as architecture/reference; hub links to Windows 11/10 endpoint docs. |

## Policy and caveats

1. **Edge telemetry hard-deny overrides allowlists.** The 22 explicit Edge/Adjust telemetry, MSN feed/rewards and experimentation endpoints in `EDGE_TELEMETRY_HARD_DENY` are always blocked, even where privacyfilters Lite or the official Edge endpoint allowlist would permit them (`edgeservices.bing.com`, `config.edge.skype.com`, `prod.rewardsplatform.microsoft.com`, etc.). Any allow entry equal to or broader than a hard-denied domain is dropped. Core browsing endpoints such as `www.bing.com` and sync/extensions at `edge.microsoft.com` remain allowed. `dc.services.visualstudio.com` is intentionally **not** in the hard-deny set: the Lite allowlist contains the broader `visualstudio.com`, and keeping that root preserves Visual Studio services. `in.appcenter.ms` is hard-denied instead.
2. **Allowlist wins at the same or lower level.** Any strict block entry equal to or below a functional allow domain is removed from effective blocks. A broader block suffix remains, with a minimal `@@||...^` exception carved out for the allowed child.
3. **Service exceptions.** The default master preserves the privacyfilters **Lite** service set (Windows Update, Defender, Microsoft Store, Office/Outlook, OneDrive, OneNote, Teams, Xbox services, Edge extension store, winget/VS Code, .NET, LinkedIn, Minecraft, GitHub, etc.), so it is less aggressive than privacyfilters Proper/No-Microsoft alone.
4. **Official Edge endpoints allowed.** Core Edge endpoints from Microsoft Learn are added to the allow set; additional domains beyond privacyfilters Lite include:
   {', '.join('`' + d + '`' for d in edge_extra)}.
5. **DNS/domain granularity only.** Host-level allows cannot exempt a single URL path. For example, allowing `edge.microsoft.com` to keep sync/extensions/management working also allows any telemetry sent to that same host.
6. **Breakage is expected.** Microsoft mixes telemetry, authentication and product traffic on the same domains. Test in your environment and add/remove allow entries as needed.
7. **Plain domain/hosts files cannot express exceptions.** Use `microsoft-edge-allowlist-domains.txt` with a blocker that supports manual allowlisting (AdGuard Home, Pi-hole, Adblock-lean). For AdGuard Home/uBlock, prefer the main Adblock file.

## Reproducibility

This folder is self-contained. `build_master.py` reads its inputs from `raw/` (snapshots of the upstream blocklist downloads) and `docs/` (Microsoft Learn HTML captures used for the functional allow endpoints), then regenerates all four output files and this README in place. The snapshots were captured on 2026-12-29; the upstream projects retain their own copyright and licenses.

```sh
python filterlist/build_master.py
```

`microsoft-filterlists.txt` lists the upstream projects and reference pages. `raw/` and `docs/` are preserved snapshots so the committed output can be rebuilt offline and audited later.
"""
    (OUT / "README.md").write_text(report, encoding="utf-8", newline="\n")

    # Check idempotence invariants and print summary
    print(f"OUT={OUT}")
    print(f"raw_union={len(raw_union)} effective_blocks={len(effective_blocks)} block_roots={len(block_roots)} allow_all={len(allow_all)} allow_exceptions={len(allow_exceptions)}")
    print(f"removed_allowed_from_blocks={len(raw_union)-len(effective_blocks)}")
    print("edge_extra:", edge_extra)
    for name, domains in block_sources.items():
        print(f"  {name}: {len(domains)} unique={per_source_new[name]}")
    for p in sorted((p for p in OUT.iterdir() if p.is_file()), key=lambda p: p.name):
        print(f"{p.name}: {p.stat().st_size} bytes sha256={hashlib.sha256(p.read_bytes()).hexdigest()[:16]}")


if __name__ == "__main__":
    main()
