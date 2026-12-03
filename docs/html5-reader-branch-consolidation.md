# HTML5 reader branch consolidation

## Branch policy

- `feature/html5-reader-default`: sole active development branch for replacing the original novel reader with HTML5 while preserving its appearance, settings and behaviour.
- `pr/html5-reader`: protected PR snapshot for upstream [PR #213](https://github.com/HuzaifaKhalid1311/DropSauce/pull/213). Do not update it as part of the default-reader migration.
- `feature/html5-reader`: retired from active development; retain the existing ref for historical recovery, rather than merging its experimental history or deleting it.
- `main`: unchanged until the migration is reviewed and approved.
- `fix/manga-list-lifecycle`: unrelated list lifecycle fix; integrate independently when appropriate.

## Consolidation audit (2026-12-03)

Compared the old feature tip `5977adf20f48964913279469d7d98abd7157d61b` with the default-reader tip `75ba29a1007583ca1bc44c78607c2f63d2a91168`. The latter already descends from PR snapshot `a3e00b7f9219de2304e009ae407ac44f59f0eeeb` (four commits ahead before this documentation commit). The 126 historical commits on the old feature branch are not a measure of missing functionality.

Reviewed the 27 paths changed on the old feature branch, comparing against the default branch, including reader settings, history, pagination, rendering, chapter transitions, resource handling and tests. The default branch retains the old reader functionality and adds native-style typography and padding adjustments, generalised content loading, remote chapter failure handling, downloaded illustration resource handling and expanded scene-separator tests. Old-only reader differences are startup/pagination/restore diagnostic logging and associated diagnostic payloads; these are not required for production and have not been reintroduced. The old-only `MangaListFragment.kt` lifecycle fix is already preserved with identical blob content on `fix/manga-list-lifecycle` (`b7ef49c3051c23b239304711f0c7fa200a7a3182`), and is deliberately excluded from the reader migration.

No application source changes were required for this consolidation. No history rewrite, blanket merge or branch deletion is necessary. This was a static source comparison, not a successful build or device regression test.

## Next steps

Continue visual and functional parity work exclusively on `feature/html5-reader-default`. Verify local EPUB, online and downloaded novel content, reader preferences, scrolling/pagination and progress migration before enabling HTML5 by default or removing the original reader. Keep unrelated bug fixes separate and note them during eventual production integration.
