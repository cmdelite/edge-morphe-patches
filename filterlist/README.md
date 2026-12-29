# Microsoft & Edge Master Blocklist

Generated on 2026-12-29 from the sources in `microsoft-filterlists.txt` plus the explicit Edge telemetry hard-deny set.

## Files

| File | Purpose |
|---|---|
| `microsoft-edge-master-blocklist.txt` | **Main deliverable.** Adblock / DNS syntax for uBlock Origin, AdGuard/AdGuard Home and Brave Shields. Contains deduplicated `||domain^` block rules plus `@@||domain^` functional exceptions. |
| `microsoft-edge-master-domains.txt` | Plain domain list of all effective blocked hostnames (for AdGuard Home domains syntax, Adblock-lean, OPNsense, etc.). |
| `microsoft-edge-master-hosts.txt` | Hosts-file format (`0.0.0.0 domain`) of the same effective blocks. |
| `microsoft-edge-allowlist-domains.txt` | Full functional allowlist (privacyfilters Lite whitelist + additional Microsoft Edge core endpoints). |

## Summary

- Raw union before filtering: **53,323** domains.
- Effective blocked domains after allowing services: **32,912**.
- Minimal blocking suffix rules: **3,775** (`||domain^` rules cover subdomains).
- Functional allow domains: **18,459**; minimal adblock exception rules: **1,787**.
- Allowed domains that were also present in strict block sources: **20,411** removed from effective blocks.

## Source coverage

| Source | Raw domains parsed | Unique-only contribution | Treatment |
|---|---:|---:|---|
| Edge telemetry hard-deny (explicit) | 22 | 8 | Blocks Edge/Adjust telemetry, attribution, MSN feed/rewards, AppCenter telemetry and Edge experimentation endpoints even when they appear in allowlists. |
| privacyfilters/Microsoft-Blocker | 53,140 | 52,148 | No-Microsoft is a superset of Proper and Lite; use it as the privacyfilters union. |
| HaGeZi Microsoft native trackers | 399 | 12 | Adblock rules parsed. |
| winkler-winsen BSI Windows 10 | 42 | 0 | Plain domain list. |
| pschneider1968 BSI telemetry | 66 | 1 | `msft_telemetry_bsi.txt` only; unrelated `blacklist_exact.txt` and third-party whitelist ignored. |
| kevle1 Windows telemetry | 155 | 30 | Plain domain list. |
| tildebyte gist | 38 | 1 | Plain domain list. |
| WindowsSpyBlocker `hosts/spy` | 347 | 101 | Included. |
| WindowsSpyBlocker `hosts/extra` | 399 | 9 | Included. |
| WindowsSpyBlocker `hosts/update` | 538 | 0 | **Excluded** from the default master: it blocks Windows Update. Kept out to preserve security updates. |
| HaGeZi `share/microsoft.txt` | — | — | Known-issues/allow-reference, not a blocklist; not imported. |
| Edge security endpoints doc | 46 | — | Parsed into functional allow exceptions. |
| Windows privacy endpoints doc | — | — | Reviewed as architecture/reference; hub links to Windows 11/10 endpoint docs. |

## Policy and caveats

1. **Edge telemetry hard-deny overrides allowlists.** The 22 explicit Edge/Adjust telemetry, MSN feed/rewards and experimentation endpoints in `EDGE_TELEMETRY_HARD_DENY` are always blocked, even where privacyfilters Lite or the official Edge endpoint allowlist would permit them (`edgeservices.bing.com`, `config.edge.skype.com`, `prod.rewardsplatform.microsoft.com`, etc.). Any allow entry equal to or broader than a hard-denied domain is dropped. Core browsing endpoints such as `www.bing.com` and sync/extensions at `edge.microsoft.com` remain allowed. `dc.services.visualstudio.com` is intentionally **not** in the hard-deny set: the Lite allowlist contains the broader `visualstudio.com`, and keeping that root preserves Visual Studio services. `in.appcenter.ms` is hard-denied instead.
2. **Allowlist wins at the same or lower level.** Any strict block entry equal to or below a functional allow domain is removed from effective blocks. A broader block suffix remains, with a minimal `@@||...^` exception carved out for the allowed child.
3. **Service exceptions.** The default master preserves the privacyfilters **Lite** service set (Windows Update, Defender, Microsoft Store, Office/Outlook, OneDrive, OneNote, Teams, Xbox services, Edge extension store, winget/VS Code, .NET, LinkedIn, Minecraft, GitHub, etc.), so it is less aggressive than privacyfilters Proper/No-Microsoft alone.
4. **Official Edge endpoints allowed.** Core Edge endpoints from Microsoft Learn are added to the allow set; additional domains beyond privacyfilters Lite include:
   `api.aadrm.cn`, `api.aadrm.de`, `api.diagnostics.office.com`, `api.msa.diagnostics.office.com`, `cdn.odc.officeapps.live.com`, `clients.config.office.net`, `cloudmessaging.edge.microsoft.com`, `cr.m365copilotapp.svc.cloud.microsoft`, `edge.microsoft.com`, `edgepasskeysenclave.microsoft.com`, `login.windows.net`, `msedge.api.cdp.microsoft.com`, `msedge.b.tlu.dl.delivery.mp.microsoft.com`, `msedge.f.dl.delivery.mp.microsoft.com`, `msedge.f.tlu.dl.delivery.mp.microsoft.com`, `msedge.sb.dl.delivery.mp.microsoft.com`, `msedge.sb.tlu.dl.delivery.mp.microsoft.com`, `msedge.sf.dl.delivery.mp.microsoft.com`, `msedge.sf.tlu.dl.delivery.mp.microsoft.com`, `msedgeextensions.b.dl.delivery.mp.microsoft.com`, `msedgeextensions.b.tlu.dl.delivery.mp.microsoft.com`, `msedgeextensions.f.dl.delivery.mp.microsoft.com`, `msedgeextensions.f.tlu.dl.delivery.mp.microsoft.com`, `msedgeextensions.sb.dl.delivery.mp.microsoft.com`, `msedgeextensions.sb.tlu.dl.delivery.mp.microsoft.com`, `msedgeextensions.sf.dl.delivery.mp.microsoft.com`, `msedgeextensions.sf.tlu.dl.delivery.mp.microsoft.com`, `privacy.microsoft.com`, `substrate.office.com`, `www.bing.com`.
5. **DNS/domain granularity only.** Host-level allows cannot exempt a single URL path. For example, allowing `edge.microsoft.com` to keep sync/extensions/management working also allows any telemetry sent to that same host.
6. **Breakage is expected.** Microsoft mixes telemetry, authentication and product traffic on the same domains. Test in your environment and add/remove allow entries as needed.
7. **Plain domain/hosts files cannot express exceptions.** Use `microsoft-edge-allowlist-domains.txt` with a blocker that supports manual allowlisting (AdGuard Home, Pi-hole, Adblock-lean). For AdGuard Home/uBlock, prefer the main Adblock file.

## Reproducibility

This folder is self-contained. `build_master.py` reads its inputs from `raw/` (snapshots of the upstream blocklist downloads) and `docs/` (Microsoft Learn HTML captures used for the functional allow endpoints), then regenerates all four output files and this README in place. The snapshots were captured on 2026-12-29; the upstream projects retain their own copyright and licenses.

```sh
python filterlist/build_master.py
```

`microsoft-filterlists.txt` lists the upstream projects and reference pages. `raw/` and `docs/` are preserved snapshots so the committed output can be rebuilt offline and audited later.
