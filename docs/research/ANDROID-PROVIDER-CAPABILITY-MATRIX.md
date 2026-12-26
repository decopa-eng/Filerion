# Android provider capability and lifecycle matrix — 2026-12-26

Research proposal only; no provider cell runtime-qualified. SRC-199..208 and earlier R-01/R-04/R-05 evidence. Capability states: advertised, confirmed for current scope, unsupported, unknown, unavailable; authorization is separate. Never treat advertised or unknown as proof of safe destructive mutation.

| Provider class | Access/identity | Read/seek and write | Safe mutation / fallback |
|---|---|---|---|
| App-private local | Profile + volume + local object identity | Regular files; check actual FS and permissions | Native rename separate from cross-provider copy/delete; no universal persistence claim |
| Shared direct path | All-files where eligible or scoped media/legacy grants; no other-app private directory access | Filesystem/mount-dependent, actual mode required | No path-only delete authorization; protect source if identity/version or target retention unknown |
| SAF local/removable | Authority + document ID + grant + current root/mount | Pipe, file, proxy or typed export; seek/truncate not assumed | Flags and returned URI distinct from durable commit; no generic conditional deletion |
| MediaStore | Profile + volume + collection/object ID + version/grant | Owned vs other-app media; partial library visibility | Use supported system-mediated write/trash/delete approval; refresh after access changes |
| SAF cloud/virtual | Provider/account/root and object, current grant | Alternate representation may differ from original; offline/stream-only possible | Label export, no silent original equivalence; preserve source on ambiguous response |
| OS-mounted SD/USB | Volume identity may be absent; session, mount state, grant | Filesystem and OEM-dependent; FAT32/exFAT/NTFS/ext4 support unverified | Detach invalidates pending operations; reconnect reauthorize/reconcile, never reuse stale path |
| Raw USB host | Hardware feature + device/session/interface + explicit permission | Device protocol, not a mounted file API; separate implementation candidate | No raw disk write, driver or universal filesystem support approved; defer to feasibility |
| Network/cloud protocol adapter | Account + endpoint + peer identity + object version | Protocol-specific range/seek/list/write | Conditional writes only where supported, scoped session, no assumed remote durability |

## Negative cases for WP-03/04/07/09/11
- Grant lost while queued/open/streaming/verifying/committing; never resume mutation from cached grant.
- Provider crash returns null descriptor; invalid mode produces FileNotFoundException; unsupported seek, unknown size, short read, close error, nontruncating writer, virtual MIME conversion, stale renamed URI.
- SD or USB detached during every phase; another device remounted at same path, absent UUID, read-only remount, unsupported filesystem, insufficient space, large files and metadata limitations.
- Root flags disagree with actual service availability; offline limited search, canceled enumeration, partial-media query and stale index. Unknown is not empty.
- Cross-profile policy blocks intent; private-space lock; account revoke; external app only receives explicit scoped URI grant.
- API 37 picker dismissal, address change, network reconnect and grant revoke; broad LAN access not inferred; peer authentication independent of permission.
- OS memory termination, foreground timeout, user Task Manager stop, reboot and lost acknowledgement: persisted safe state; no automatic destructive replay. Test UI status and source preservation.
- Physical qualification: candidate minimum API 29, API 30/32/33/34/35/36/37 and current minor SDK, AOSP/Pixel plus Samsung and at least one additional OEM where accessible; actual min/target selected at R-20. Emulator tests do not replace USB/SD/OEM/profile/power tests. Unsupported environments explicitly marked, not passed.

No library adopted; R-04 and R-05 discovery accepted; runtime qualification remains open. Provider-specific concurrency, target retention, conditional mutation and storage error evidence still block destructive move acceptance.

See [mutation contract](SAFECORE-MUTATION-CONTRACT.md) for conservative defaults and [name/size probe](experiments/NAME-PREFLIGHT-PROBE.md) for host-only preflight evidence.
