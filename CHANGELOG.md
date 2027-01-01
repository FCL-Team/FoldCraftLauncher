# Changelog

## [1.3.5.6] - 2027-01-01

### 中文

#### ⚡ 优化

1. **HTTP 缓存支持 Last-Modified 条件请求与有效期 (#2120)**：`CacheRepository` 此前只在响应带 `ETag` 时建立缓存。现在 `cacheData` 合并解析多值 `Cache-Control`（`no-store` 直接不缓存、`no-cache` 跳过有效期、`max-age` 计算过期时间）与 `Expires`；仅有 `Last-Modified` 或仅有 `max-age` 时也会缓存，`ETagItem` 新增 `expires` 字段持久化过期时间。`getCachedRemoteFile(URL, boolean checkExpires)` 在调用方要求时对过期条目抛出 `CacheExpiredException`；`injectConnection` 在无 ETag 时补 `If-Modified-Since` 头，继续优先 ETag。`FetchTask` 在发起请求前先尝试未过期缓存，命中直接返回；304 返回后缓存文件不可读时删除索引条目、关闭 ETag 条件并重连重下。`removeRemoteEntry` 改为写锁并在删除后立即持久化索引；`saveETagIndex` 通过索引文件修改时间判断磁盘上是否有其他实例写入的新条目，先合并再写回；更新条目时仅在哈希变化时删除旧缓存文件。

2. **减少模组信息请求流量 (#2119)**：`HttpRequest` 文本响应新增 `createTextConnection()`，未显式指定 `Accept-Encoding` 时默认请求 gzip；`NetworkUtils.isGzipEncoded` 兼容大小写与 `x-gzip`。Modrinth 仓库 `getRemoteVersionsById(id, gameVersion)` 在请求中带 `game_versions` 与 `include_changelog=false`，并按「项目 id + 游戏版本」缓存；CurseForge 仓库新增按游戏版本与加载器过滤的 `getRemoteVersionsById(id, gameVersion, loader)` 及 `FileListQuery`，分类请求补充 `classId`。`ModCheckUpdatesTask` 改为每个模组一个任务，先用 `getRemoteVersionsByLocalFiles` 按 50 个一批批量匹配 CurseForge 指纹（命中结果与确定未命中永久缓存），再复用同一 `FileListQuery` 的版本列表；`pickLatest` 从 CurseForge 与 Modrinth 结果中取发布日期较新者。`RemoteModCache` 新增 `getCached` / `putCached`，供只读缓存与负缓存使用。

#### 🐛 修复

1. **一键下载前置按目标实例加载器选择文件 (#2129 #2132)**：`ModDependenciesResolver.resolve` 新增 `targetLoaders` 参数，`DownloadPage.targetLoaders` 通过 `LibraryAnalyzer.analyze(...).getModLoaders()` 取得目标实例实际安装的加载器（版本未知或解析失败返回空集合，退回所选模组版本自身标注）。通用包为其他加载器声明的前置会被静默跳过而不记为失败；`findLatestCompatible` 在游戏版本匹配但无加载器交集时仅接受无加载器标注的文件作为备选，项目完全没有目标加载器文件时视为无关加载器而跳过。Quilt 实例兼容 Fabric 模组、Cleanroom 实例兼容 Forge 模组。

2. **非中文界面不显示模组中文翻译前缀**：`ModListPage.ModInfoObject` 在构造时用 `LocaleUtils.isChinese(context)` 记录界面语言，`getDisplayName()` 仅在中文界面且 `projectInfo.mainName()` 含中文时拼接 `[中文名]远端标题` 前缀。

#### 🔧 其他

1. **印尼语翻译更新**：`values-in/strings.xml` 同步 Weblate 更新，补充崩溃原因相关条目（`game_crash_reason_*`、`game_crash_title` 等）并调整 `action_refresh` 等术语。

### English

#### ⚡ Improvements

1. **HTTP cache support for Last-Modified conditional requests and expiration (#2120)**: `CacheRepository` previously created cache entries only when the response carried an `ETag`. `cacheData` now merges and parses multi-value `Cache-Control` (`no-store` skips caching entirely, `no-cache` skips expiration, `max-age` computes the expiration time) and `Expires`; entries are also cached when only `Last-Modified` or only `max-age` is present, and `ETagItem` gains an `expires` field that persists the expiration time. `getCachedRemoteFile(URL, boolean checkExpires)` throws `CacheExpiredException` for expired entries when the caller asks for it; `injectConnection` sends `If-Modified-Since` when there is no ETag, still preferring ETag. `FetchTask` first tries the unexpired cache before sending a request and returns immediately on a hit; if a cached file is unreadable after a 304, it removes the index entry, disables the ETag condition and reconnects to redownload. `removeRemoteEntry` now uses the write lock and saves the index immediately after removal; `saveETagIndex` checks the index file's modification time to detect new entries written by other instances and merges them before writing back; when updating an entry, the old cache file is deleted only if the hash changed.

2. **Less network traffic for mod information requests (#2119)**: `HttpRequest` text responses now use the new `createTextConnection()`, requesting gzip by default unless `Accept-Encoding` is explicitly set; `NetworkUtils.isGzipEncoded` accepts case differences and `x-gzip`. Modrinth's `getRemoteVersionsById(id, gameVersion)` adds `game_versions` and `include_changelog=false` to the request and caches by project id plus game version; the CurseForge repository adds `getRemoteVersionsById(id, gameVersion, loader)` filtered by game version and loader plus `FileListQuery`, and category requests now include `classId`. `ModCheckUpdatesTask` now creates one task per mod, first batch-matches CurseForge fingerprints 50 at a time via `getRemoteVersionsByLocalFiles` (hits and definite misses are cached permanently), then reuses the version list of the same `FileListQuery`; `pickLatest` takes the newer release date from the CurseForge and Modrinth results. `RemoteModCache` gains `getCached` / `putCached` for read-only cache lookups and negative caching.

#### 🐛 Bug Fixes

1. **One-click dependency downloads select files by the target instance's loaders (#2129 #2132)**: `ModDependenciesResolver.resolve` gains a `targetLoaders` parameter, and `DownloadPage.targetLoaders` obtains the loaders actually installed in the target instance via `LibraryAnalyzer.analyze(...).getModLoaders()` (an empty set when the version is unknown or analysis fails, falling back to the selected mod version's own metadata). Dependencies declared by a universal package only for other loaders are skipped silently instead of being reported as failures; `findLatestCompatible` accepts unannotated files as a fallback when game versions match but loaders do not intersect, and treats a project with no files for the target loader at all as unrelated to the instance and skips it. Quilt instances can use Fabric mods and Cleanroom instances can use Forge mods.

2. **No Chinese translation prefix for mods in non-Chinese interfaces**: `ModListPage.ModInfoObject` records the interface language with `LocaleUtils.isChinese(context)` at construction, and `getDisplayName()` only prepends the `[Chinese name]remote title` prefix in Chinese interfaces when `projectInfo.mainName()` contains Chinese.

#### 🔧 Other

1. **Indonesian translation update**: `values-in/strings.xml` synced from Weblate, adding crash-reason strings (`game_crash_reason_*`, `game_crash_title`, etc.) and adjusting terminology such as `action_refresh`.

## [1.3.5.5] - 2026-12-27

### 中文

#### ✨ 新功能

1. **模组列表搜索支持显示名、翻译名与远端标题 (#2121)**：`ModListPage` 的搜索过滤从「文件名 || 远端标题」改为 `ModInfoObject.getSearchableNames()`，参与匹配的名称包括文件名、本地名称（`title`）、当前显示名、远端标题，以及 `projectInfo` 的 `mainName()` / `subName()` / `abbrName()` / `displayName()`（空字符串过滤）。新增 `getDisplayName()` 统一显示名生成：远端信息未加载时为本地名称与版本，加载后为远端标题，若 `projectInfo.mainName()` 含中文则显示为 `[中文名]远端标题`，列表与搜索共用，此前 `applyRemoteMod` 中单独拼前缀的逻辑收敛到该方法。未解析远端信息的条目在输入搜索词时由 `LocalModListAdapter.startSearchQueries()` 在后台查询（`searchJobs` 与可见条目的 `jobs` 分开，`searchQueryLimiter = Semaphore(4)` 限制并发，延迟 200ms 发起），远端信息返回后在 `ModListPage.onRemoteModLoaded()` 中判断是否命中当前 `searchPredicate`，命中则按基础列表顺序增量插入搜索结果（`itemsProperty` 中前一个已显示条目之后），不整体刷新列表；`cancelSearchQueries()` 在清空搜索词、取消搜索或页面分离时取消查询，页面重新附着时按当前搜索条件恢复查询。查询逻辑抽成 `queryRemoteMod()` + `applyLookup()`，同一 `fileName` 在搜索查询与可见条目查询间由 `searchJobs` 去重，`applyLookup` 仅在 UI 线程写回条目且已由其他查询写入时跳过。

2. **native 致命错误转发到游戏日志 (#2099)**：新增 `crash_log_hook.c`（`create_crash_log_hooks`），在 `exit_hook.c` 初始化时通过 bytehook 全局 hook `abort`、`__assert2`、`android_set_abort_message`，把 `[FCL-native]` 前缀的日志写入 stderr（已重定向到游戏日志管道）：`abort()` 附带调用点（`BYTEHOOK_RETURN_ADDRESS() - 1`），`__assert2` 输出 `文件:行号 函数: 表达式`，`android_set_abort_message` 输出消息。崩溃路径不能阻塞在管道上，也不应触碰 stdio 锁，`crash_log_write_raw()` 临时把 `STDERR_FILENO` 切为 `O_NONBLOCK`、写完恢复，管道已满或写入失败时丢弃剩余日志；消息用栈上 1024 字节缓冲 `vsnprintf` 格式化后直接 `write()`。`jre_launcher.c` 的 `abort_waiter_thread` 收到信号后先调用 `dump_abort_info()` 输出信号名、pid/tid 与 `/proc/self/maps` 中含 `.so` / `linker` 的映射（上限 300 行 / 32KB，截断时追加 `[FCL] maps truncated`），再走原有的 `nominal_exit`；`abort_signal_tid` 由 `abort_waiter_handler` 记录，读 pipe 失败或短读时按 `SIGABRT` 兜底；`sigaction` 结构体注册前 `memset` 清零并 `sigemptyset(sa_mask)`。`fcl_loader.c` 的 `logger_thread` 修复日志管道 EOF 时空转：写端全部关闭（`read` 返回 0）时关闭读端并退出，错误分支不再重复 close 已关闭的写端。`exit_hook.c` 的 exit hook 改走 `FCL_LOG` 并检查 stub 为 NULL，修正函数指针转换。ART 的 CHECK 走 `__android_log_assert` 变参，无法转发。

#### 🐛 修复

1. **下载页切换后分页状态与结果错乱 (#2122 #2124)**：旧实现只保留一个 `TaskExecutor executor`，新搜索会取消旧任务；且 `search()` 直接把发起时状态写进当前模式的 `searchState`，切模式后旧回调既把 loading 相位复位到错误模式，又用页面字段 `pageId` / `pageCount` 判断和回写，导致切回时结果、页码与 loading 状态错乱，甚至永久 loading。现 `DownloadSearchViewModel.State` 新增 `searchRequestId`，每次搜索自增并在回调里校验，过期回调直接丢弃；在途任务改为按页面 id 存放的 `Map<Integer, TaskExecutor> searchExecutors`，只取消本模式上一次请求，切换模式不打断其他模式的搜索，`getExecutor()` 返回当前 `pageId` 的任务；`search()` 在发起时对 `aggregate`、当前下载源、聚合/单源仓库、单源分类与 `selectedModLoader` 做快照，后台线程不再读取会被切换改写的页面字段（`searchAggregated` 与 `toSingleSourceCategory` 改为接收仓库或来源参数）。结果与失败态无论当前是否停留在该模式都写回发起时捕获的 `startState`（含 `result` / `pageCount` / `adapter`），仅在 `active` 时更新界面；`pageOffset` 回写 `startState.pageOffset`，`pageCount` 取 `outcome.totalPages()` 而非页面字段。`restoreSearchState` 恢复顺序改为失败态 → 在途（本页实例的任务仍在跑则 `setLoading(true)`，任务属于已销毁旧实例则重新搜索）→ 已有结果 → 重新搜索。另 `restoreResult()` 失败分支补 `setLoading(false)`，搜索失败后恢复筛选控件可用状态。

2. **部分设备返回桌面崩溃**：`MainActivity` 在主界面按返回键时原本发送 `Intent(Intent.ACTION_MAIN)` + `Intent.CATEGORY_HOME` + `FLAG_ACTIVITY_NEW_TASK` 启动桌面，部分缺少 `DEVICE_POWER` 权限的设备会因此崩溃；现改为 `finishAffinity()` 后再 `exitProcess(0)`。

#### 🔧 其他

1. **印尼语翻译更新**：`values-in/strings.xml` 同步 Weblate 更新，新增 `game_crash_reason_mod_resolution_missing`、`menu_controls_style`、`modrinth_category_tweaks`、`settings_launcher_animation_speed`、`mods_check_updates_source`、`menu_settings_quick_input_button`、`install_installer_install_offline_extension`、`settings_fcl_renderer_desc` 等条目，并修正部分术语（如 `Otentikasi` → `Autentikasi`）。

### English

#### ✨ New Features

1. **Mod list search supports display names, translated names and remote titles (#2121)**: `ModListPage`'s search filter changed from "file name || remote title" to `ModInfoObject.getSearchableNames()`, matching file name, local name (`title`), current display name, remote title, and `projectInfo`'s `mainName()` / `subName()` / `abbrName()` / `displayName()` (blank strings filtered out). The new `getDisplayName()` centralizes display-name generation: before remote info loads it is the local name and version, after loading it is the remote title, prefixed as `[Chinese name]remote title` when `projectInfo.mainName()` contains Chinese; both the list and search use it, replacing the prefix logic previously inlined in `applyRemoteMod`. For entries without remote info, `LocalModListAdapter.startSearchQueries()` queries in the background when a search term is entered (`searchJobs` kept separate from visible-row `jobs`, with `searchQueryLimiter = Semaphore(4)` capping concurrency and a 200ms delay before each request); once remote info arrives, `ModListPage.onRemoteModLoaded()` checks the current `searchPredicate` and, on a match, inserts the entry incrementally at the position following the previous displayed entry in `itemsProperty` instead of refreshing the whole list. `cancelSearchQueries()` cancels the queries when the search text is cleared, the search is cancelled, or the page detaches, and the page resumes them from the current search predicate when re-attached. Lookup was extracted into `queryRemoteMod()` + `applyLookup()`, with `searchJobs` deduplicating the same `fileName` between search and visible-row queries; `applyLookup` writes entries on the UI thread only and skips entries already filled by another query.

2. **Native fatal errors forwarded to the game log (#2099)**: New `crash_log_hook.c` (`create_crash_log_hooks`) hooks `abort`, `__assert2` and `android_set_abort_message` globally through bytehook when `exit_hook.c` initializes, writing `[FCL-native]`-prefixed lines to stderr (already redirected to the game log pipe): `abort()` logs its caller (`BYTEHOOK_RETURN_ADDRESS() - 1`), `__assert2` prints `file:line function: expression`, and `android_set_abort_message` prints the message. Because the crash path must neither block on the pipe nor touch stdio locks, `crash_log_write_raw()` temporarily switches `STDERR_FILENO` to `O_NONBLOCK` and restores the flags afterwards, dropping the remaining bytes when the pipe is full or the write fails; messages are formatted with `vsnprintf` into a 1024-byte stack buffer and written with `write()`. In `jre_launcher.c`, `abort_waiter_thread` now calls `dump_abort_info()` on the received signal to print the signal name, pid/tid and the `.so` / `linker` mappings from `/proc/self/maps` (capped at 300 lines / 32KB, with `[FCL] maps truncated` appended when truncated) before the existing `nominal_exit`; `abort_signal_tid` is recorded by `abort_waiter_handler`, a failed or short pipe read falls back to `SIGABRT`, and each `sigaction` is zeroed with `memset` and `sigemptyset(sa_mask)` before registration. `logger_thread` in `fcl_loader.c` fixes a busy spin at log pipe EOF: when all write ends are closed (`read` returns 0) it closes the read end and exits, and the error branch no longer closes the already-closed write end again. The exit hook in `exit_hook.c` now logs through `FCL_LOG`, checks the stub for NULL and fixes the function pointer cast. ART's CHECK path goes through the variadic `__android_log_assert` and cannot be forwarded.

#### 🐛 Bug Fixes

1. **Download page pagination state and results getting mixed up after switching modes (#2122 #2124)**: The old implementation kept a single `TaskExecutor executor` that new searches cancelled, and `search()` wrote the initiating state directly into the current mode's `searchState`; after a mode switch the stale callback reset the loading phase on the wrong mode and read/wrote the page fields `pageId` / `pageCount`, corrupting results, page numbers and loading state on return, even leaving the page stuck in loading. `DownloadSearchViewModel.State` now carries `searchRequestId`, incremented per search and checked in the callback so stale callbacks are dropped. In-flight tasks are stored per page id in `Map<Integer, TaskExecutor> searchExecutors`, cancelling only the previous request of the same mode so switching modes does not interrupt other modes' searches; `getExecutor()` returns the task for the current `pageId`. `search()` snapshots `aggregate`, the current download source, the aggregate/single-source repositories, the single-source category and `selectedModLoader` at launch so background threads no longer read page fields mutated by switching (`searchAggregated` and `toSingleSourceCategory` now take repository/source parameters). Results and failures are always written back to the captured initiating `startState` (`result` / `pageCount` / `adapter`) whether or not the page is still on that mode, with UI updates only when `active`; `pageOffset` is restored from `startState.pageOffset` and `pageCount` comes from `outcome.totalPages()` rather than a page field. `restoreSearchState` now restores in the order failure -> in-flight (show loading if the task belongs to this page instance, re-search if it belongs to a destroyed old instance) -> cached result -> fresh search. `restoreResult()` also calls `setLoading(false)` in the failure branch so the filter controls become usable again after a failed search.

2. **Crash when returning to the home screen on some devices**: The back key on `MainActivity`'s main page used to send `Intent(Intent.ACTION_MAIN)` + `Intent.CATEGORY_HOME` + `FLAG_ACTIVITY_NEW_TASK` to launch the home screen, which crashed on some devices lacking the `DEVICE_POWER` permission; it now calls `finishAffinity()` followed by `exitProcess(0)`.

#### 🔧 Other

1. **Indonesian translation update**: `values-in/strings.xml` synced from Weblate, adding `game_crash_reason_mod_resolution_missing`, `menu_controls_style`, `modrinth_category_tweaks`, `settings_launcher_animation_speed`, `mods_check_updates_source`, `menu_settings_quick_input_button`, `install_installer_install_offline_extension`, `settings_fcl_renderer_desc` and others, and correcting terminology (e.g. `Otentikasi` -> `Autentikasi`).

## [1.3.5.4] - 2026-12-22

### 中文

#### ⚡ 优化

1. **游戏内日志窗口改用 RecyclerView 重写 (#2115)**：旧实现 `LogWindow` 是 `ScrollView` 内嵌单个 `FCLTextView`，每条日志都 `append` 到同一文本并滚到底部，行数增长后文本重排与整段重绘都会阻塞 UI 线程。现 `LogWindow` 改为 `RecyclerView` 子类，内部 `LogLineAdapter` 使用 `ListAdapter` + `DiffUtil` 按行 id 增量更新；日志线程只在 `synchronized` 块内把字符写入 `lines`（上限 100 行、单行上限 2048 字符、忽略 `\r`）与未换行的 `partialLine`，并以 100ms 间隔合并一次 `flush()`，由 UI 线程批量构建快照提交列表。窗口不可见或脱离窗口时 `active` 置为 false 并清空缓冲，避免后台持续排版；用户主动滚动后不再强制跟随，原本贴底时则在布局完成后检查 `canScrollVertically(1)` 并调用 `scrollToTail()`，高于视口的尾行用 `scrollToPositionWithOffset` 底部对齐。`auto_log_tint` 属性改由 `LogWindow` 统一监听主题回调并重新着色可见行，不再依赖 `FCLTextView`；`GameMenu` / `JarExecutorMenu` 的显隐调用同步改用 `View.VISIBLE` / `View.GONE`。

#### 🐛 修复

1. **首页皮肤预览在熄屏/切后台后消失 (#2058 #2096)**：`MainUI.onPause` 此前用 `View.GONE` 隐藏 `SkinViewer`，这会销毁 `SurfaceTexture` 与 EGL 上下文，而渲染线程初始化失败或 `eglSwapBuffers` 失败时直接停止不再恢复，`onResume` 又受 `isShowing()` 限制，回到前台后皮肤保持空白。现 `onPause` 只调用 `onPause()` 停帧、不再改可见性；`SkinViewer` 记忆当前 `SurfaceTexture` 与宽高，新增可重复调用的 `ensureRendering()`，在 `onResume`、`onAttachedToWindow`、`onWindowVisibilityChanged` 与尺寸变化时触发恢复。EGL 资源与 `Choreographer` 帧循环状态全部移入内部 `RenderWorker`，EGL 重建在其渲染线程内完成；`initEGL` 失败标记 `eglInvalid` 并在下一次恢复入口重试，`eglSwapBuffers` 失败立即重建（单次帧循环最多重试一次，仍失败则停帧等待下次恢复），并修复 `releaseRenderThread` 误杀新线程的竞态；`SkinRenderer.onSurfaceChanged` 对 0 尺寸直接返回，避免 NaN 投影矩阵。`MainUI.onResume` 改用 `isAttachedToWindow()` 判断当前页。
2. **下载详情页请求失败时错误状态被加载状态覆盖 (#2107)**：`RemoteModDownloadPage` / `RemoteModInfoPage` 的版本与截图请求在 `whenComplete` 中先调用 `setLoading(false)` 再处理异常，而 `setLoading(false)` 会把内容区重新设为可见，盖住只显示重试按钮的失败视图；依赖加载回调更是在异常时访问为 null 的 `result` 触发空指针异常，重试入口直接消失。现异常分支先 `setFailed()` 后直接返回，不再调用 `setLoading(false)`；`setLoading` 与 `setScreenshotLoading` 在每次调用时都把 `retry` / `screenshotRetry` 置为 `GONE`，请求失败只保留重试入口。
3. **版本列表贴顶时顶部新增条目不可见**：`InstallerListPage` 与 `VersionInstallPage` 的 `applyFilters()` 直接调用 `adapter.submitList(...)`，列表处于顶部时新增条目插入头部，RecyclerView 为保持锚点会继续显示旧条目，新条目落在视野上方。现提交前记录 `!recyclerView.canScrollVertically(-1)`，在 `ListAdapter` 的提交完成回调里若原本贴顶则 `scrollToPosition(0)`，已下滑时保留当前位置。

#### 🔧 其他

1. **内置游戏版本数据更新**：`assets/game/versions.txt` 追加 `26.4-snapshot-8` ~ `26.4-snapshot-10`、`26.4-pre-1` ~ `26.4-pre-3`、`26.4-rc-1`、`26.4-rc-2`、`26.4`、`26.4.1-rc-1` ~ `26.4.1-rc-4` 与 `26.4.1`，这些版本可直接在版本列表中安装。

### English

#### ⚡ Improvements

1. **In-game log window rewritten with RecyclerView (#2115)**: The old `LogWindow` was a `ScrollView` wrapping a single `FCLTextView` that appended every log and scrolled to the bottom, so once the line count grew, text relayout and whole-view repainting blocked the UI thread. `LogWindow` is now a `RecyclerView` subclass whose `LogLineAdapter` is a `ListAdapter` + `DiffUtil` that updates incrementally by line id; the logging thread only writes characters into `lines` (max 100 lines, max 2048 chars per line, `\r` ignored) and the unterminated `partialLine` inside a `synchronized` block, coalescing refresh work into one `flush()` every 100ms so the UI thread builds a snapshot and submits it in batches. When the window is hidden or detached, `active` becomes false and the buffer is cleared, so nothing lays out in the background; a user who scrolls up is no longer forced along, while a list that was pinned to the bottom checks `canScrollVertically(1)` after layout and calls `scrollToTail()`, bottom-aligning a last line taller than the viewport through `scrollToPositionWithOffset`. The `auto_log_tint` attribute is now handled by `LogWindow`, which listens to theme callbacks and recolors the visible rows instead of relying on `FCLTextView`; visibility calls in `GameMenu` / `JarExecutorMenu` now use `View.VISIBLE` / `View.GONE`.

#### 🐛 Bug Fixes

1. **Home screen skin preview disappearing after screen lock or going to the background (#2058 #2096)**: `MainUI.onPause` used to hide `SkinViewer` with `View.GONE`, which destroyed the `SurfaceTexture` and the EGL context; the render thread stopped for good when initialization or `eglSwapBuffers` failed, and `onResume` was also gated by `isShowing()`, so the skin stayed blank after returning to the foreground. `onPause` now only calls `onPause()` to stop frames and no longer changes visibility; `SkinViewer` remembers the current `SurfaceTexture` and its size and gained a repeatable `ensureRendering()` that triggers recovery from `onResume`, `onAttachedToWindow`, `onWindowVisibilityChanged` and size changes. The EGL resources and the `Choreographer` frame loop state moved into an inner `RenderWorker`, and EGL is rebuilt on its render thread; a failed `initEGL` sets `eglInvalid` to retry at the next recovery entry point, a failed `eglSwapBuffers` rebuilds immediately (at most one retry per frame loop, then stops frames until the next recovery), the race where `releaseRenderThread` killed a new thread was fixed, and `SkinRenderer.onSurfaceChanged` returns early for zero sizes to avoid a NaN projection matrix. `MainUI.onResume` now uses `isAttachedToWindow()` to check the current page.
2. **Error state on download detail pages overwritten by the loading state after a failed request (#2107)**: The version and screenshot requests in `RemoteModDownloadPage` / `RemoteModInfoPage` called `setLoading(false)` before handling the exception in `whenComplete`, and `setLoading(false)` made the content area visible again on top of the failure view that only shows the retry button; the dependency callback additionally dereferenced a null `result` on failure, throwing a `NullPointerException` and losing the retry entry altogether. The failure branch now calls `setFailed()` and returns immediately without calling `setLoading(false)`; both `setLoading` and `setScreenshotLoading` always set `retry` / `screenshotRetry` to `GONE`, so a failed request only leaves the retry entry visible.
3. **New entries at the top invisible when the version list is scrolled to the top**: `applyFilters()` in `InstallerListPage` and `VersionInstallPage` called `adapter.submitList(...)` directly, so when the list was at the top and new entries were inserted at the head, RecyclerView kept its anchor and continued showing the old entries, leaving the new ones above the viewport. The code now records `!recyclerView.canScrollVertically(-1)` before submitting, and `scrollToPosition(0)` in the `ListAdapter` commit callback when the list was at the top, keeping the position when it was already scrolled down.

#### 🔧 Other

1. **Built-in game version data updated**: `assets/game/versions.txt` now includes `26.4-snapshot-8` ~ `26.4-snapshot-10`, `26.4-pre-1` ~ `26.4-pre-3`, `26.4-rc-1`, `26.4-rc-2`, `26.4`, `26.4.1-rc-1` ~ `26.4.1-rc-4` and `26.4.1`, which can be installed directly from the version list.

## [1.3.5.3] - 2026-12-17

### 中文

#### ✨ 新功能

1. **内置 JRE 25 更新至 25.0.6 (#2063 #2090)**：各 ABI 的 `bin-arm.tar.xz`、`bin-arm64.tar.xz`、`bin-x86_64.tar.xz`、`universal.tar.xz` 与 `app_runtime/java/jre25/version` 同步替换（4 → 5），修复 JLI Holder 方法缺失。`SplashActivity` 解包运行环境时按 version 文件比对，已安装的旧运行时会重新解压，无需清除数据。

#### 🐛 修复

1. **崩溃页打开长日志时黑屏闪退 (#2109)**：旧实现 `JVMCrashActivity.init()` 先将整份日志读成单个字符串，再 `split` 出行列表逐行 `append` 进 `ScrollView` 内的单个 `FCLTextView`，大日志会因整串复制与超大 TextView 布局而黑屏或闪退。现新增 `CrashLogSource`，在 IO 线程用 64KB 缓冲流式扫描建立行偏移索引（`LongArray`），超长行按 UTF-8 字符边界每 1024 字节切段，扫描时同步流式提取 Fabric 报错区块（标记可跨段，上限 4KB）与 `hs_err_pid` 路径；按需读行优先使用 `FileChannel.map` 映射（不超过 2GB），否则回退 `FileChannel.read`，并带 256 项 LRU 行缓存。界面由 `ScrollView` 改为 `RecyclerView` + `CrashLogAdapter` 逐行虚拟化展示，新增可拖动滚动条 `CrashLogScrollBar` 按首个可见行比例跳转；加载超过 150ms 才显示进度环，失败时在 `log_status` 显示错误文本，加载完成前禁用上传按钮；`onDestroy` 释放 `CrashLogSource` 的句柄与缓存。
2. **MTR 4.0.5 初始化崩溃 (#2094)**：内置 MioLibPatcher 新增 `MessageBuffer` 补丁，把 msgpack 的 `isAndroid` 判定改为 `false` 并回退 `Unsafe` 实现，避免缺失 `MessageBufferU` 类的打包模组（如 MTR）在 `java.runtime.name` 含 Android 时初始化失败；同步更新 `MioLibPatcher.jar` 与 `.sha1`。
3. **oshi 7.x 初始化失败 (#2102 #2103)**：游戏侧类加载器（Fabric Knot）不暴露补丁 jar 内的类，`LinuxLibcFunctions` 的 clinit 注入仍引用补丁 jar 内的 `OshiLibcFunctionsStub`，执行时抛 `NoClassDefFoundError`，导致 oshi 初始化失败并连带 AsyncParticles 崩溃。同步 MioLibPatcher 41e1512：桩方法改为 transform 时注入目标类自身，删除 `OshiLibcFunctionsStub`；同步更新内置 jar 与 sha1。
4. **模组列表选中行的未勾选复选框与背景同色不可见 (#2108)**：选中行背景取 `theme.getColor()`，与未勾选复选框的勾色相同，无法分辨勾选状态；暗色主题下主题事件回调直接读 `theme.color` 取色也不正确。新增 `applySelectionStyle` 统一设置行背景（选中 `theme.getColor()`、未选中 `theme.ltColor`）与复选框 `buttonTintList`（勾选或选中时用 `theme.opaqueDkColor`，未勾选且未选中用 `theme.opaqueColor`），点击与主题刷新共用；主题回调跳过首次事件并用 `post` 在 `FCLCheckBox` 重设 tint 之后写回，同时校验 `bindingAdapterPosition` 对应的当前数据仍是原条目。

### English

#### ✨ New Features

1. **Built-in JRE 25 updated to 25.0.6 (#2063 #2090)**: The `bin-arm.tar.xz`, `bin-arm64.tar.xz`, `bin-x86_64.tar.xz` and `universal.tar.xz` archives of every ABI were replaced together with `app_runtime/java/jre25/version` (4 -> 5), fixing the missing JLI Holder method. `SplashActivity` compares against the version file when unpacking runtimes, so an already installed old runtime is unpacked again on the next launch without clearing data.

#### 🐛 Bug Fixes

1. **Crash page going black or crashing on long logs (#2109)**: The old `JVMCrashActivity.init()` read the whole log into one string, split it into lines and appended them one by one into a single `FCLTextView` inside a `ScrollView`, so large logs went black or crashed from the full-string copies and the oversized TextView layout. The new `CrashLogSource` scans the file on an IO thread with a 64KB buffer to build a line-offset index (`LongArray`), cuts overlong lines every 1024 bytes on UTF-8 character boundaries, and streams out the Fabric error block (markers may span segments, capped at 4KB) and the `hs_err_pid` path during the scan; lines are read on demand through a `FileChannel.map` mapping (up to 2GB) or `FileChannel.read` otherwise, with a 256-entry LRU line cache. The UI switched from a `ScrollView` to a `RecyclerView` with `CrashLogAdapter` virtualizing the lines, plus a draggable `CrashLogScrollBar` that jumps by the first visible line's fraction; the progress ring only appears after 150ms of loading, failures show in `log_status`, the upload button is disabled until loading finishes, and `onDestroy` releases the `CrashLogSource` handle and cache.
2. **MTR 4.0.5 failing at initialization (#2094)**: The bundled MioLibPatcher gained a `MessageBuffer` patch that forces msgpack's `isAndroid` check to `false` and falls back to the `Unsafe` implementation, so packaged mods missing the `MessageBufferU` class (such as MTR) no longer fail to initialize when `java.runtime.name` contains Android; `MioLibPatcher.jar` and its `.sha1` were updated together.
3. **oshi 7.x failing at initialization (#2102 #2103)**: The game-side classloader (Fabric Knot) does not expose classes from the patch jar, yet `LinuxLibcFunctions` clinit injection still referenced `OshiLibcFunctionsStub` from that jar, throwing `NoClassDefFoundError` and failing oshi initialization, which in turn crashed AsyncParticles. MioLibPatcher was synced to 41e1512: stub methods are now injected into the target class itself during transform and `OshiLibcFunctionsStub` is removed; the bundled jar and sha1 were updated together.
4. **Unchecked checkbox invisible on selected mod list rows (#2108)**: A selected row's background used `theme.getColor()`, the same color as the unchecked checkbox, so the check state could not be told apart, and the theme event callback read `theme.color` directly, which was also wrong in dark themes. The new `applySelectionStyle` sets both the row background (selected `theme.getColor()`, unselected `theme.ltColor`) and the checkbox `buttonTintList` (checked or selected `theme.opaqueDkColor`, unchecked and unselected `theme.opaqueColor`), shared by clicks and theme refreshes; the theme callback skips the first event and posts the update after `FCLCheckBox` resets its tint, verifying that the data at `bindingAdapterPosition` is still the original entry.

## [1.3.5.2] - 2026-12-12

### 中文

#### ✨ 新功能

1. **左右菜单交换**：启动器设置「启动器」页新增「交换左右菜单」开关（`settings_launcher_swap_menus`，存于 SharedPreferences `"launcher"` 的 `swapMenus`，默认关闭）。开启后 `MainActivity.applyMenuPosition` 用 `ConstraintSet` 交换竖排菜单与内容面板的约束：竖排菜单贴屏幕右边缘、内容面板贴左边缘，`uiLayout` 仍夹在两者之间并保持内容面板宽度为屏幕 25%；竖排菜单内的菜单项由 `START` 约束改为 `END` 贴右，`updateLeftMenuBackground` 与新增的 `bg_right_menu_swapped.xml` 把背景圆角镜像到另一侧。双指手势的触发区域从右半屏改为左半屏、显示/隐藏方向反转（右滑显示、左滑隐藏），收起平移量（`menuHiddenOffset`）与 `playAnim` 入场方向同步取反；交换模式下 `fixSkinViewerPosition` 直接返回，因为内容区向左扩展时靠右约束的皮肤预览位置本就保持不变。设置页开关经 `setSwapMenus` 立即应用，无需重启。

#### ⚡ 优化

1. **启动加载耗时 (#2059 #2062)**：版本列表不再阻塞启动——`Profile.gameDir` 改为以 `repository.baseDirectory` 为唯一数据源的 getter/setter，构造 `Profile` 时不再触发 `changeDirectory`；`Profiles.init` 先注册 `RefreshedVersionsEvent` 监听、再调用 `refreshVersionsAsync().start()`，事件回调经 `Schedulers.androidUIThread()` 切回主线程后绑定选中版本并自增 `versionsRefreshed`。`DefaultGameRepository.versions` 改 `volatile`，`refreshVersions` 用 `refreshLock` 串行化并补 `refreshFailed` 标记：解析抛异常时若从未加载过则降级为空版本列表、否则保留原列表，`RefreshedVersionsEvent` 改在锁外派发；`Profile.selectedVersionListeners` 改 `CopyOnWriteArrayList`，`checkSelectedVersion` 在刷新失败时不再改写选中版本。主界面版本卡片随加载完成刷新——`MainActivity.setupVersionDisplay` 改用 `combine(Profiles.selectedVersion, Profiles.versionsRefreshed)`，`loadVersion(version, tick)` 按 (profile, version, tick) 去重，仓库尚未加载完成时保持进度态、由 tick 重入，刷新失败时显示 `version_load_failed`；`launchVersion`、`Versions.checkVersionForLaunching`、`Versions` 打开整合包选择页与 `LocalModpackPage.onInstall` 在 `repository.isLoaded` 为 false 时提示 `version_loading` 并中止，避免后台加载期间误判「版本不存在」或覆盖同名版本。插件与图片解码——`PluginManager` 把扫描到的插件包名写入 SharedPreferences `"launcher"` 的 `plugin_scan_packages`（JSON 数组），启动时只按缓存包名逐个 `getApplicationInfo` 查询（`collectApp`），仅缓存缺失或被 `invalidate()` 置位 `skipCacheOnce` 时才 `queryIntentActivities` 全量扫描（`fullScan`）；缓存命中后延迟 2 秒在后台全量校验，发现插件增删则重写缓存并重建各插件列表（`refreshPlugins`）。`PluginApp.icon` 改为 `lazy` 按需 `loadIcon`，启动不再解析各插件 APK 图标。新增 `ImageUtil.loadScaled`：先用 `inJustDecodeBounds` 读尺寸，再以 2 的幂 `inSampleSize` 降采样到不低于屏幕分辨率，`ThemeData` 与 `ThemeEngine` 的背景图加载共用该入口，高分辨率壁纸不再按原尺寸解码与上传纹理。控制器样式落盘——`ButtonStyles` / `DirectionStyles` 新增 `addStyles(List)`，应用期间 `batchUpdating` 抑制 `updateStylesStorages` 逐条保存，结束后统一 `saveStyles()` 一次，`Controller` 的布局加载与 json 导入两条路径改用批量入口。`RuntimeUtils.isLatest` 只在 assets 的 version 声明存在后才读取已安装版本，声明缺失时直接视为无需安装。

#### 🐛 修复

1. **SDL 渲染下创建 OpenGL ES 上下文失败与 GLFW 解绑 SDL 上下文 (#2086)**：`sdl_hook.c` 中 `EGL_CONTEXT_MAJOR_VERSION_KHR` / `EGL_CONTEXT_MINOR_VERSION_KHR` 的取值写错（误用 0x30FB / 0x30FC），导致剔除 KHR 版本属性的归一化逻辑判断失准，部分宿主的 `eglCreateContext` 返回 `EGL_BAD_ATTRIBUTE`。现常量修正为 0x3098 / 0x30FB（前者与 `EGL_CONTEXT_CLIENT_VERSION` 同值）；`eglCreateContext` / `eglChooseConfig` 改为原始请求优先，仅在失败后才剔除 KHR 版本属性并以 `EGL_CONTEXT_CLIENT_VERSION` 重试，`eglChooseConfig` 在 `num_config` 为 NULL 时直接采用原始结果，避免成功调用被兼容重试改判为失败；`normalizeEglContextAttribs` 在 ES 语义下用 `CLIENT_VERSION` 补回主版本，失败兜底按渲染器 `LIBGL_ES` 取 2 或 3，避免 ES3 后端被降成 ES2。GLES 兼容仅对移动 ES 渲染器生效：`POJAV_RENDERER` 为 `opengles*` 或 `POJAVEXEC_EGL` 指向 `libmobileglues.so`（比较忽略大小写）时启用，`desktopgl`、`gallium_*`、`custom_gallium`、`vulkan_zink` 保持原始请求。`SDL_EGL_GetProcAddress` 的解析出口补齐 EGL 代理注入，与 `SDL_LoadFunction`、bytehook hook 路径一致；`pojavMakeCurrent` 在 `sdlHookGetPrimaryWindow()` 非 NULL（SDL 渲染已接管窗口）时直接返回，GLFW 不得再切换或解绑 SDL 管理的 context。
2. **SDL 手柄枚举与热插拔加固 (#2087)**：`SDLControllerManager` 的 `pollInputDevices` 此前单个设备处理异常会中断整轮枚举，且断开设备依赖全量重扫兜底。现逐设备隔离异常，失败数记入 `detectionFailureCount` 供调用方判断枚举是否完整；新增 `removeInputDeviceSafely`（返回是否命中）与 `deviceRemoved` 按设备 id 精准移除，未命中时调用方可回退全量枚举。`isDeviceSDLJoystick` 过滤 `InputDevice.isVirtual()`（如 deviceId 为 -1 的 `VIRTUAL_KEYBOARD`），`getJoystickName` 防御 `InputDevice.getName()` 返回 null，并去除 Linux HID collection 后缀恢复厂商原始名称。`deviceAdded` 加 `synchronized`，拔出设备时注销传感器监听；摇杆处理器、haptic 处理器与 JNI 入口统一补空指针保护，`SDLAudioManager` 重新初始化前注销遗留的音频设备回调。另补充 USB 手柄厂商 ID，BLE 服务发现前检查管理器状态。

### English

#### ✨ New Features

1. **Swap left and right menus**: Launcher settings gained a "Swap Left and Right Menus" switch (`settings_launcher_swap_menus`, stored in SharedPreferences `"launcher"` as `swapMenus`, off by default). When enabled, `MainActivity.applyMenuPosition` swaps the constraints of the vertical menu and the content panel through a `ConstraintSet`: the vertical menu hugs the right screen edge and the content panel the left, while `uiLayout` remains between them and keeps the content panel at 25% of the screen width; the menu items are constrained to `END` instead of `START`, and `updateLeftMenuBackground` along with the new `bg_right_menu_swapped.xml` mirror the background corner radii to the other side. The two-finger gesture region moves from the right half to the left half and the show/hide direction is reversed (swipe right to show, left to hide), and both the hidden offset (`menuHiddenOffset`) and the `playAnim` entrance direction flip as well; in swapped mode `fixSkinViewerPosition` returns early because the end-constrained skin preview keeps its position when the content area extends to the left. The setting applies immediately through `setSwapMenus` without a restart.

#### ⚡ Improvements

1. **Startup load time (#2059 #2062)**: The version list no longer blocks startup - `Profile.gameDir` became a getter/setter backed by `repository.baseDirectory` as the single source of truth, so constructing a `Profile` no longer triggers `changeDirectory`; `Profiles.init` registers the `RefreshedVersionsEvent` listener first and then calls `refreshVersionsAsync().start()`, with the event callback hopping to the main thread through `Schedulers.androidUIThread()` before binding the selected version and incrementing `versionsRefreshed`. `DefaultGameRepository.versions` became `volatile`, `refreshVersions` is serialized by `refreshLock` and gained a `refreshFailed` flag: when parsing throws and versions were never loaded it degrades to an empty list, otherwise it keeps the previous list, and `RefreshedVersionsEvent` is now fired outside the lock; `Profile.selectedVersionListeners` became a `CopyOnWriteArrayList` and `checkSelectedVersion` no longer rewrites the selected version after a failed refresh. The main screen version card follows loading completion - `MainActivity.setupVersionDisplay` now uses `combine(Profiles.selectedVersion, Profiles.versionsRefreshed)`, `loadVersion(version, tick)` deduplicates by (profile, version, tick), keeps the progress state while the repository is still loading and re-enters through the tick, and shows `version_load_failed` after a failed refresh; `launchVersion`, `Versions.checkVersionForLaunching`, the modpack selection page in `Versions` and `LocalModpackPage.onInstall` show `version_loading` and abort while `repository.isLoaded` is false, so a background load cannot be mistaken for a missing version or overwrite a same-named one. Plugins and image decoding - `PluginManager` writes the scanned plugin package names to SharedPreferences `"launcher"` under `plugin_scan_packages` (a JSON array), and startup only queries those cached package names through `getApplicationInfo` (`collectApp`), falling back to a full `queryIntentActivities` scan (`fullScan`) only when the cache is missing or `invalidate()` set `skipCacheOnce`; a cached scan schedules a full background verification after 2 seconds that rewrites the cache and rebuilds the plugin lists (`refreshPlugins`) when plugins were added or removed. `PluginApp.icon` became a `lazy` field, so startup no longer parses every plugin APK icon. The new `ImageUtil.loadScaled` reads the bounds with `inJustDecodeBounds` first and then downsamples by a power-of-two `inSampleSize` down to the screen resolution; `ThemeData` and `ThemeEngine` share that path for background images, so high-resolution wallpapers are no longer decoded and uploaded as textures at their original size. Controller style persistence - `ButtonStyles` / `DirectionStyles` gained `addStyles(List)`, which suppresses the per-style `updateStylesStorages` save through `batchUpdating` and saves once at the end, and both the layout loading and the json import paths in `Controller` use the batch entry. `RuntimeUtils.isLatest` now reads the installed version only after the assets version declaration exists, treating a missing declaration as already up to date.

#### 🐛 Bug Fixes

1. **OpenGL ES context creation failing under SDL rendering and GLFW unbinding the SDL context (#2086)**: The values of `EGL_CONTEXT_MAJOR_VERSION_KHR` / `EGL_CONTEXT_MINOR_VERSION_KHR` in `sdl_hook.c` were wrong (0x30FB / 0x30FC), so the normalization that strips the KHR version attributes judged incorrectly and `eglCreateContext` returned `EGL_BAD_ATTRIBUTE` on some hosts. The constants are now 0x3098 / 0x30FB (the former equals `EGL_CONTEXT_CLIENT_VERSION`); `eglCreateContext` / `eglChooseConfig` now try the original request first and only strip the KHR version attributes and retry with `EGL_CONTEXT_CLIENT_VERSION` after a failure, `eglChooseConfig` takes the original result as-is when `num_config` is NULL so a successful call is never turned into a failure by the compatible retry, `normalizeEglContextAttribs` restores the major version through `CLIENT_VERSION` under ES semantics, and the final fallback reads `LIBGL_ES` (2 or 3) so an ES3 backend is not downgraded to ES2. The GLES compatibility only applies to mobile ES renderers: it is enabled when `POJAV_RENDERER` starts with `opengles` or `POJAVEXEC_EGL` points at `libmobileglues.so` (compared case-insensitively), while `desktopgl`, `gallium_*`, `custom_gallium` and `vulkan_zink` keep their original requests. The `SDL_EGL_GetProcAddress` resolution outlet now injects the EGL proxies like the `SDL_LoadFunction` and bytehook paths do, and `pojavMakeCurrent` returns early when `sdlHookGetPrimaryWindow()` is not NULL (SDL already owns the render window), so GLFW cannot make current or unbind the context SDL manages.
2. **SDL controller enumeration and hot-plug handling hardened (#2087)**: A single failing device in `SDLControllerManager.pollInputDevices` used to abort the whole enumeration, and disconnected devices relied on a full rescan. Each device is now isolated, failures are counted in `detectionFailureCount` for the caller to judge whether the enumeration was complete, and the new `removeInputDeviceSafely` (returning whether the device was found) together with `deviceRemoved` removes a disconnected controller precisely by device id, letting the caller fall back to a full enumeration when it misses. `isDeviceSDLJoystick` filters out `InputDevice.isVirtual()` (such as the `VIRTUAL_KEYBOARD` with device id -1), `getJoystickName` defends against `InputDevice.getName()` returning null and strips the Linux HID collection suffix to restore the vendor name. `deviceAdded` is now `synchronized`, sensor listeners are unregistered when a device is unplugged, null checks were added across the joystick handler, the haptic handler and the JNI entry points, and `SDLAudioManager` unregisters leftover audio device callbacks before reinitializing. USB controller vendor ids were added and the BLE service discovery now checks the manager state first.

## [1.3.5.1] - 2026-12-07

### 中文

#### ✨ 新功能

1. **摇杆上滑疾跑 (#2035)**：方向控件编辑页（`EditDirectionDetails` / `view_edit_direction_event.xml`）新增「上滑疾跑（仅摇杆样式）」开关、疾跑阈值滑块（10%~100%，默认 80%）与疾跑键值选择（默认左 Ctrl）。`DirectionEventData` 新增 `swipeSprint` / `sprintThreshold` / `sprintKeycode` 三个字段，接入 `clone()`、`toJson` 与 `fromJson`，旧布局缺少这些字段时回退默认值。`ControlDirection.setRockerPosition` 每次推杆都按「触点位移 / 最大位移 × 100」算出比例，`updateSwipeSprint` 在推杆方向为 `DIRECTION_UP` 且比例达到阈值时触发；触发后阈值下探 10%（不低于死区）形成滞回带，避免临界位置反复按下 / 释放；只有状态真正变化时才经 `menu.getInput().sendKeyEvent` 发送按键。杆体回中、死区判定与释放全部方向时都会复位疾跑键，前进锁保持触发时的疾跑状态。
2. **微软账户皮肤管理页披风预览图**：披风列表由纯文字 `FCLButton` 改为 inflate `item_account_cape.xml` 的卡片（`FCLImageView` 预览、名称与「选中」标记），选中项经 `applySelectableItemStyle` 高亮。新增 `fetchCapeTexture` 以 8 秒超时下载披风贴图并缓存进 `ConcurrentHashMap`，列表缩略图与激活后的 3D 预览共用同一份位图；`cropCapeFront` 按标准 64×32 贴图的 (1,1) 起点、10×16 区域截取正面，非标准尺寸按比例换算。缩略图以 `BitmapDrawable` 并关闭 `isFilterBitmap` 显示，避免像素画放大发虚；文字颜色取 `ThemeEngine.getSystemAutoTint`，状态文字叠加 60% 透明度。

#### ⚡ 优化

1. **控制器仓库迁移至 WebP 瘦身镜像**：数据源从 `FCL-Controllers` 换为 `FCL-Controllers-Slim`（`ControllerRepoPage.CONTROLLER_GITHUB` 指向 GitHub raw，CNB 镜像由 `repo.miawa.cn/fcl_controllers/` 改为 `https://cnb.cool/fcl-mirror/FCL-Controllers/-/git/raw/main/`）。列表图标、下载页图标与截图改为 `icon.webp` / `NN.webp`；`ControllerUploadPage` 新增 `convertToWebp`，先用 `inJustDecodeBounds` 预读尺寸、以 2 的幂 `inSampleSize` 预降采样，再按长边缩放（图标 512、截图 2048）并以质量 80 编码，Android 11 起用 `WEBP_LOSSY`。

#### 🐛 修复

1. **加载超大模组版本列表时写缓存 OOM 崩溃 (#2075)**：`RemoteModCache.store` 此前先 `GSON.toJson` 生成整份 JSON 字符串，之后才比较单条上限（2MB），超大条目在被丢弃前已付出完整字符串与 StringBuilder 扩容副本的内存代价；`OutOfMemoryError` 属于 `Error`，绕过 `getOrFetch` 的 `catch (Exception)`，直接让启动器崩溃。现改为把结果直接序列化进限长 `BoundedWriter`，累计长度超过上限即抛 `EntryTooLargeException` 中止序列化，Gson 包装成 `JsonIOException` 后识别 cause、记录日志并跳过该条目，不再生成完整字符串；负缓存路径不变。
2. **切换 UI 缩放或语言后打开下载页模组页签崩溃 (#2065)**：下载页搜索状态挂在 Activity 作用域的 `DownloadSearchViewModel`，Activity 因配置变化重建时 ViewModel 保留，其中的列表 adapter 仍引用已销毁的旧 Activity 和页面视图，新页面恢复搜索结果复用它，Glide 加载图标时抛 `You cannot start a load for a destroyed activity`。`DownloadSearchViewModel` 新增 `releaseAdapters()`（遍历各模式状态清空 adapter），`MainActivity.onDestroy` 在 `isChangingConfigurations` 时调用；`DownloadPage` 的搜索回调在宿主 `isDestroyed()` / `isFinishing()` 时只保存结果与页数（失败时记录失败状态），不再创建 adapter 或驱动旧页面视图，搜索结果本身仍跨重建保留。
3. **26.4-pre-3 启动找不到 JNA natives**：26.4-pre-3 起 Mojang 改用自编译的 JNA，依赖版本号为 `5.19.1-mojang`，`LauncherHelper` 直接拿该字符串当版本号去匹配内置 natives，路径对不上导致启动失败。现解析 `net.java.dev.jna:jna:` 依赖时用 `substringBefore('-')` 去掉后缀，按上游 `5.19.1` 加载（其 Android 端 so 与上游一致）。

### English

#### ✨ New Features

1. **Swipe sprint on the direction rocker (#2035)**: The direction control editor (`EditDirectionDetails` / `view_edit_direction_event.xml`) gained a "Swipe Sprint (Only for rocker style)" toggle, a sprint threshold slider (10%~100%, default 80%) and a sprint keycode picker (left Ctrl by default). `DirectionEventData` gained `swipeSprint` / `sprintThreshold` / `sprintKeycode`, wired into `clone()`, `toJson` and `fromJson`, with missing fields in older layouts falling back to the defaults. `ControlDirection.setRockerPosition` computes the push ratio as "touch displacement / max displacement x 100" on every move, and `updateSwipeSprint` triggers when the push direction is `DIRECTION_UP` and the ratio reaches the threshold; once active the threshold drops by 10% (but not below the dead zone) to form a hysteresis band, so a position on the edge does not press and release the key repeatedly, and the key is only sent through `menu.getInput().sendKeyEvent` when the state actually changes. Centering the rocker, falling into the dead zone and releasing all directions reset the sprint key, while the forward lock keeps the sprint state it was triggered with.
2. **Cape previews in the Microsoft account skin page**: The cape list changed from text-only `FCLButton`s to cards inflated from `item_account_cape.xml` (an `FCLImageView` preview, the name and the Active marker), with the selected item highlighted through `applySelectableItemStyle`. A new `fetchCapeTexture` downloads the cape texture with an 8-second timeout and caches it in a `ConcurrentHashMap`, shared by the list thumbnails and the 3D preview after activation; `cropCapeFront` crops the front side from (1,1) with a size of 10x16 on the standard 64x32 texture, scaled proportionally for non-standard sizes. Thumbnails are shown through a `BitmapDrawable` with `isFilterBitmap` disabled so the pixel art does not blur when enlarged; text color comes from `ThemeEngine.getSystemAutoTint` and the state text is drawn at 60% alpha.

#### ⚡ Improvements

1. **Controller repository moved to WebP slimming mirrors**: The data source changed from `FCL-Controllers` to `FCL-Controllers-Slim` (`ControllerRepoPage.CONTROLLER_GITHUB` now points to GitHub raw, and the CNB mirror changed from `repo.miawa.cn/fcl_controllers/` to `https://cnb.cool/fcl-mirror/FCL-Controllers/-/git/raw/main/`). List icons, download page icons and screenshots now use `icon.webp` / `NN.webp`; `ControllerUploadPage` gained `convertToWebp`, which reads the size with `inJustDecodeBounds`, pre-downsamples with a power-of-two `inSampleSize`, scales to the longest-side cap (512 for icons, 2048 for screenshots) and encodes at quality 80, using `WEBP_LOSSY` on Android 11 and above.

#### 🐛 Bug Fixes

1. **OOM crash when caching a huge mod version list (#2075)**: `RemoteModCache.store` used to run `GSON.toJson` to build the whole JSON string first and only then compare it against the per-entry cap (2MB), so an oversized entry already paid for the complete string plus the StringBuilder's grown copy before being dropped; `OutOfMemoryError` is an `Error` and bypassed the `catch (Exception)` in `getOrFetch`, crashing the launcher directly. The result is now serialized straight into a length-limited `BoundedWriter`, which throws `EntryTooLargeException` to abort serialization once the accumulated length exceeds the cap; Gson wraps it into `JsonIOException`, whose cause is recognized so the entry is logged and skipped without ever building the full string. The negative-cache path is unchanged.
2. **Crash opening the download page mod tab after changing the UI scale or language (#2065)**: The download page search state lives in the Activity-scoped `DownloadSearchViewModel`; when the Activity is recreated for a configuration change the ViewModel survives, and its cached list adapter still referenced the destroyed Activity and its page views, so a new page restoring the search results reused it and Glide threw `You cannot start a load for a destroyed activity` while loading icons. `DownloadSearchViewModel` gained `releaseAdapters()` (clearing the adapter of every mode's state), called from `MainActivity.onDestroy` when `isChangingConfigurations`; the `DownloadPage` search callback now, when the host is `isDestroyed()` / `isFinishing()`, only stores the results and page count (recording the failure state on error) instead of creating an adapter or driving the old page views. The search results themselves still survive the recreation.
3. **26.4-pre-3 failing to find the JNA natives at launch**: Since 26.4-pre-3 Mojang ships its own JNA build with the dependency version `5.19.1-mojang`, and `LauncherHelper` used that string as the version to match the bundled natives, so the path did not exist and the launch failed. Parsing `net.java.dev.jna:jna:` now strips the suffix with `substringBefore('-')` and loads upstream `5.19.1`, whose Android shared objects are identical to upstream.

## [1.3.5.0] - 2026-12-02

### 中文

#### ✨ 新功能

1. **新增 UI 缩放设置 (#2041)**：启动器设置新增「UI 缩放」档位，提供 75% / 100% / 125% / 150% / 175% / 200% 六档。新增 `com.tungsten.fcllibrary.util.UiScale`（`SCALES` 为上述六档，当前档位存于 SharedPreferences `"launcher"` 的 `uiScale`，默认 100）：`wrap(context)` 在非 100% 时复制 `Configuration` 并把 `densityDpi` 按档位比例放大（`createConfigurationContext`），界面内全部 dp/sp 尺寸随之等比缩放；默认 100% 时原样返回、不包装，未调整过设置的设备保持系统原生显示效果。`FCLActivity.attachBaseContext` 改为 `UiScale.wrap(LocaleUtils.setLanguage(base))`，与语言切换共用同一条 context 包装链；`LauncherSettingPage` 切换档位后调用 `getActivity().recreate()` 立即生效。`positionOf` 对未知档位回退到 100% 档，并修正了钳制逻辑误伤第一档、选 75% 后设置页回显为 100% 的问题。

#### ⚡ 优化

1. **控制布局加载与启动扫描速度 (#2031)**：`Controllers` 的布局列表此前注册了元素 extractor（`observableArrayList(controller -> new Observable[]{controller})`），任意布局的任意属性变化都会触发全量保存——把列表内所有布局（包括按键数据尚未加载的轻量对象）完整解析后逐个写盘，因此启动和切换布局时随布局总数线性变慢。现改为不注册元素监听的普通 `ObservableList`，失效只由增删元素触发：新增的 `onControllersChanged` 只对新增布局调用自身 `saveToDisk()`，删除布局交给 `cleanupOrphanControllers` 把磁盘上不在内存列表的 json 改名 `.bak` 保留。新增 `LayoutMetadataScanner` 按字节扫描布局文件：跳过 UTF-8 BOM，按括号深度整体跳过 `viewData` 而不逐 token 解析，仅当布局 id 命中目标时才截取原文交给 `ControlViewGroup.ViewData.Serializer`；`buttonStyles` / `directionStyles` 同样只保留原文，由 `Controller.parseLightweight0` 解析并注册样式。`parseLightweight` 与 `loadViewGroupData` 由此不再遍历整份文件，加载耗时不再随布局内按键数量增长。`controllerVersion` 未声明时的哨兵值由 `Constants.CONTROLLER_VERSION` 改为 `Integer.MIN_VALUE`，显式声明的负值按原值保留交由版本校验处理。组复制 / 新建 / 改名 / 删除 / 上下移动（`GameMenu`、`ViewGroupAdapter`、`ViewGroupDialog`）与 `Controller.upgrade()` 补充显式落盘，不再依赖已移除的列表兜底链；新增 `LayoutMetadataScannerTest` 覆盖扫描行为。

#### 🐛 修复

1. **打开快捷输入等启动器弹窗触发游戏暂停 (#2051)**：`JVMActivity.onWindowFocusChanged` 此前把窗口焦点原样经 `notifySdlWindowFocus` 转发给 SDL，而快捷输入、发送键值等启动器弹窗会短暂抢走窗口焦点，游戏据此进入「失去焦点时暂停」弹出暂停菜单。现 SDL 焦点改为跟随活动的前后台状态：新增 `sdlWindowFocused` 字段记录上次状态，`onWindowFocusChanged` 仅在重新获得焦点时转发获焦，`onPause` / `onResume` 分别转发失焦 / 获焦，`setSdlWindowFocus` 对重复状态去重，且仅在 `SdlBridge.getSdlEnabled()` 开启时调用 `SDLActivity.nativeFocusChanged`。
2. **控件下载页截图被拉伸裁剪 (#2044)**：截图此前直接以 `ImageView` 作为 ListView 的 item 并 `override(Target.SIZE_ORIGINAL)` 按原图尺寸加载，2400x1080 等大图会把 item 撑到原始高度、与列表布局错位并被裁剪。新增 `item_controller_screenshot.xml`（`match_parent` 宽、`wrap_content` 高，`adjustViewBounds` + `fitCenter`），`ControllerScreenshotAdapter` 改为 inflate 该布局并以 tag 复用 `ImageView`；Glide 解码上限设为 1280 并显式指定 `DownsampleStrategy.FIT_CENTER`——默认的 `CENTER_OUTSIDE` 策略在放大系数大于 1 时不会降采样，反而把 2400x1080 放大到约 2844x1280，加上 FIT_CENTER 后实际解码为 1280x576，解码上限与内存优化才真正生效。

### English

#### ✨ New Features

1. **New UI Scale setting (#2041)**: Launcher settings gained a "UI Scale" option with six levels: 75% / 100% / 125% / 150% / 175% / 200%. The new `com.tungsten.fcllibrary.util.UiScale` object stores the level in SharedPreferences `"launcher"` under `uiScale` (default 100); `wrap(context)` copies the `Configuration` and scales `densityDpi` by the level ratio (`createConfigurationContext`) whenever it is not 100%, so every dp/sp dimension scales proportionally, while the default 100% returns the context untouched so devices that never changed the setting keep the system-native display. `FCLActivity.attachBaseContext` now runs `UiScale.wrap(LocaleUtils.setLanguage(base))`, sharing the same context-wrapping chain as language switching; `LauncherSettingPage` calls `getActivity().recreate()` right after a change so it applies immediately. `positionOf` falls back to the 100% level for unknown values, and its clamp no longer treats the first level specially, fixing the setting page showing 100% after 75% was chosen.

#### ⚡ Improvements

1. **Control layout loading and startup scanning speed (#2031)**: The layout list in `Controllers` used to register an element extractor (`observableArrayList(controller -> new Observable[]{controller})`), so any property change of any layout triggered a full save that parsed every layout in the list (including lightweight objects whose key data was never loaded) and wrote each one back to disk, making startup and layout switching scale linearly with the number of layouts. It is now a plain `ObservableList` without element listeners, so invalidation only comes from element additions and removals: the new `onControllersChanged` saves only the newly added layout through its own `saveToDisk()`, and removals are handled by `cleanupOrphanControllers`, which renames json files on disk that are no longer in the list to `.bak`. The new `LayoutMetadataScanner` scans layout files byte by byte: it skips a UTF-8 BOM, skips `viewData` wholesale by bracket depth instead of parsing it token by token, and hands the raw slice to `ControlViewGroup.ViewData.Serializer` only when the target layout id matches; `buttonStyles` / `directionStyles` are likewise kept raw and parsed and registered by `Controller.parseLightweight0`. `parseLightweight` and `loadViewGroupData` therefore no longer walk the whole file, and loading time no longer grows with the number of keys inside a layout. The sentinel for an undeclared `controllerVersion` changed from `Constants.CONTROLLER_VERSION` to `Integer.MIN_VALUE`, and explicitly declared negative values are kept as-is for version validation. Group copy / create / rename / delete / move up or down (`GameMenu`, `ViewGroupAdapter`, `ViewGroupDialog`) and `Controller.upgrade()` now save explicitly instead of relying on the removed list fallback; a new `LayoutMetadataScannerTest` covers the scanner.

#### 🐛 Bug Fixes

1. **Opening launcher dialogs such as quick input pausing the game (#2051)**: `JVMActivity.onWindowFocusChanged` used to forward the window focus to SDL through `notifySdlWindowFocus` unchanged, and launcher dialogs such as quick input or send key briefly steal window focus, so the game took the focus loss as a pause trigger and opened the pause menu. SDL focus now follows the activity's foreground state instead: a new `sdlWindowFocused` field tracks the last state, `onWindowFocusChanged` forwards only a regained focus, `onPause` / `onResume` forward loss / gain respectively, `setSdlWindowFocus` ignores duplicate states, and `SDLActivity.nativeFocusChanged` is only called when `SdlBridge.getSdlEnabled()` is on.
2. **Screenshots stretched and cropped on the controller download page (#2044)**: The download page used a bare `ImageView` as the ListView item and loaded at `override(Target.SIZE_ORIGINAL)`, so large screenshots such as 2400x1080 stretched the item to the original height, misaligning it with the list and cropping it. A new `item_controller_screenshot.xml` (`match_parent` width, `wrap_content` height, `adjustViewBounds` and `fitCenter`) is inflated by `ControllerScreenshotAdapter` and its `ImageView` is reused through the view tag; Glide decoding is capped at 1280 with an explicit `DownsampleStrategy.FIT_CENTER`, because the default `CENTER_OUTSIDE` strategy does not downsample when the scale factor is above 1 and actually enlarged the 2400x1080 image to about 2844x1280, whereas FIT_CENTER produces 1280x576 and makes the cap and memory savings effective.

## [1.3.4.9] - 2026-11-27

### 中文

#### ✨ 新功能

1. **内置 Java 运行环境更新**：JRE 8 升至 1.8.0_482（jreAssets 的 version 13 → 14）、JRE 17 升至 17.0.21.1（12 → 13）、JRE 21 升至 21.0.13.1（12 → 13）、JRE 25 升至 25.0.5.1（3 → 4）。各 ABI 的 bin-*.tar.xz 与 universal.tar.xz 整体替换；SplashActivity 解包运行环境时按 version 文件比对，已安装的旧运行时会在下次启动自动重新解压，无需清除数据。

#### ⚡ 优化

1. **游戏窗口改为不透明合成**：JVMActivity 对游戏 TextureView 显式调用 setOpaque(true) 与 setAlpha(1.0f)，HWUI 合成时直接覆盖而不做全屏混合；values / values-night / values-v31 三套主题移除 windowTranslucentNavigation，避免窗口被 SurfaceFlinger 判定为半透明而无法走 HWC 直出、每帧退回 GPU 客户端合成。在无限制帧率下可减少每帧固定合成开销。

#### 🐛 修复

1. **FFmpeg 插件以标准命令名暴露进游戏 PATH (#2039)**：插件把 ffmpeg / ffprobe 打包为 native 目录内的 libffmpeg.so、libffprobe.so，此前只把插件目录加入 PATH，命令名对不上，游戏内按 PATH 探测 ffmpeg 的模组（如 Frameback）无法命中；java_exec_hooks.c 的 exec hook 也只覆盖程序名为 "ffmpeg" 的 Java 调用。FFmpegPlugin 由 Java 重写为 Kotlin object：新增 FCLPath.FFMPEG_BIN_DIR（files/ffmpeg_bin），在目录内维护名为 ffmpeg / ffprobe、指向插件可执行文件的符号链接，启动时把该目录置于 PATH 最前；插件目录仍保留在 LD_LIBRARY_PATH（libffmpeg.so 无 RUNPATH，依赖库同在插件目录内）。链接缺失、悬空或仍指向旧插件目录时重建；插件禁用、卸载或升级后重置状态并清理悬空链接；单个链接失败只跳过该项，主命令 ffmpeg 链接不可用时目录不进入 PATH。FCLauncher 缓存启动器进程的原始 PATH（SYSTEM_PATH），修复重复启动时环境变量逐次叠加的问题。
2. **内置 MobileGlues 配置回落到 MG 自身默认**：用户未在启动器里配置过 MG 选项时 prefs 为空，writeMobileGluesConfig 直接返回，MG 于是使用自身默认（enableExtTimerQuery=false、maxGlslCacheSize=0 等），与启动器默认不一致。RendererPlugin 新增 builtinEnvConfigMap，按 builtinEnvSpecs 汇总用户配置与启动器默认值：启动次数开关 MG_COUNT_LAUNCH 是环境变量，不写 config.json；函数级 MultiDraw 异常项（ORDERED 且 checkable）未启用时保持未配置（跟随全局序），启用时写入 enabled 后缀与当前快照序；其余开关型写 enabled 后缀，普通项写值。启动时整份写入 MG/config.json，原生侧写入的未知键（如 hideMGEnvLevel）保留原值，内容无变化时不重写。
3. **开启限帧时的 CPU 异常占用 (#2036)**：Minecraft 的 RenderSystem.limitDisplayFPS 在每帧末尾调用 glfwWaitEventsTimeout 等待到下一帧截止时间，LWJGL 移植里的该实现为空，渲染线程在 while 循环里反复读取时钟，形成忙等。现按截止时间 LockSupport.parkNanos 睡到点，并在末尾留自旋窗口吸收线程从 park 唤醒到实际被调度的延迟；剩余时间不足自旋余量时不再 park，高帧率场景退化为纯自旋以保证退出时刻精确；等待超过 3ms（120 帧及以下）时自旋余量由 2ms 降到 1.5ms，减少低帧率下的空转。不处理事件（事件仍由主循环 glfwPollEvents 处理），timeout 为 0 / NaN / Inf 时立即返回。3.3.3 与 3.4.1 的 merged-modules 组件同步重建，资源 version 文件刷新使设备端重新解压新 jar。
4. **版本列表的模组数量与实际不一致 (#2034)**：VersionCache 统计模组数量时把 mods 目录下所有普通文件都计入，已禁用的文件与非模组附属文件同样被统计。现按扩展名过滤，只统计 .jar / .zip / .litemod。
5. **举手蹦跳动画跳跃时头顶被裁切**：蹦跳抬升 3 像素使头顶帽层越过取景上沿。PlayerAnimation 新增 open val cameraPullback（模型像素，0 为沿用默认取景），SkinRenderer.cameraDistance 在基础距离上叠加该值并保持 10~256 的钳制，HandsUpJumpingAnimation 固定后拉 4.2 模型像素，整个动画期间取景不随蹦跳相位变化，其余动画沿用默认取景。

### English

#### ✨ New Features

1. **Built-in Java runtimes updated**: JRE 8 is now 1.8.0_482 (jreAssets version 13 -> 14), JRE 17 is 17.0.21.1 (12 -> 13), JRE 21 is 21.0.13.1 (12 -> 13) and JRE 25 is 25.0.5.1 (3 -> 4). The bin-*.tar.xz and universal.tar.xz archives of every ABI were replaced wholesale; SplashActivity compares the runtime assets against the version file, so an already installed older runtime is unpacked again on the next launch without clearing data.

#### ⚡ Improvements

1. **Opaque composition for the game window**: JVMActivity explicitly calls setOpaque(true) and setAlpha(1.0f) on the game TextureView so HWUI overwrites instead of blending over the whole screen; all three theme sets (values / values-night / values-v31) drop windowTranslucentNavigation so SurfaceFlinger no longer treats the window as translucent and can send it through HWC instead of falling back to per-frame GPU client composition. At an unlimited frame rate this removes a fixed per-frame composition cost.

#### 🐛 Bug Fixes

1. **FFmpeg plugin exposed under standard command names in the game PATH (#2039)**: The plugin ships ffmpeg / ffprobe as libffmpeg.so and libffprobe.so inside its native directory, but only that directory was added to PATH, so the command names did not match and mods probing PATH for ffmpeg (such as Frameback) could not find it; the exec hook in java_exec_hooks.c also only covered Java calls whose program name is "ffmpeg". FFmpegPlugin was rewritten from Java into a Kotlin object: the new FCLPath.FFMPEG_BIN_DIR (files/ffmpeg_bin) holds symlinks named ffmpeg / ffprobe pointing at the plugin executables, and the directory is placed at the front of PATH at launch; the plugin directory stays in LD_LIBRARY_PATH because libffmpeg.so has no RUNPATH and its dependencies live next to it. A missing, dangling or stale link is recreated; disabling, uninstalling or upgrading the plugin resets the state and cleans up dangling links; a single failing link only skips that command, and when the primary ffmpeg link is unavailable the directory is left out of PATH. FCLauncher caches the launcher process' original PATH (SYSTEM_PATH), fixing the environment variable growing on every relaunch.
2. **Built-in MobileGlues falling back to MG's own defaults**: When the user had never configured MG options in the launcher the prefs map was empty and writeMobileGluesConfig returned early, so MG used its own defaults (enableExtTimerQuery=false, maxGlslCacheSize=0, ...), which differ from the launcher defaults. RendererPlugin gained builtinEnvConfigMap, which walks builtinEnvSpecs to combine user configuration with launcher defaults: the launch counter MG_COUNT_LAUNCH is an environment variable and is not written to config.json; per-function MultiDraw exceptions (ORDERED and checkable) stay unconfigured while disabled (following the global order) and write the enabled suffix plus the current snapshot order when enabled; other toggles write the enabled suffix and plain options write their value. The whole map is written to MG/config.json at launch, unknown keys written by the native side (such as hideMGEnvLevel) are preserved, and the file is not rewritten when nothing changed.
3. **Abnormal CPU usage with the frame limiter enabled (#2036)**: Minecraft's RenderSystem.limitDisplayFPS calls glfwWaitEventsTimeout at the end of every frame to wait for the next frame deadline, but that method was empty in the LWJGL port, so the render thread kept reading the clock in a while loop and busy-waited. It now sleeps with LockSupport.parkNanos until the deadline and spins at the end to absorb the delay between waking from park and actually being scheduled; when the remaining time is shorter than the spin window it no longer parks, and at high frame rates it degrades to pure spinning so it still exits exactly on time. For waits longer than 3ms (120 FPS and below) the spin window shrinks from 2ms to 1.5ms to reduce idle spinning at low frame rates. Events are not processed (the main loop still calls glfwPollEvents), and a timeout of 0 / NaN / Inf returns immediately. The 3.3.3 and 3.4.1 merged-modules components were rebuilt and the runtime version files refreshed so the new jars are unpacked on the device.
4. **Mod count in the version list not matching the actual mods (#2034)**: VersionCache counted every regular file in the mods directory, including disabled files and non-mod side files. It now filters by extension and only counts .jar / .zip / .litemod.
5. **Top of the head clipped while jumping in the hands-up animation**: The 3-pixel jump lift pushed the hat layer above the top edge of the framing. PlayerAnimation gained an open val cameraPullback (model pixels, 0 keeps the default framing), SkinRenderer.cameraDistance adds it to the base distance while keeping the 10..256 clamp, and HandsUpJumpingAnimation pulls the camera back by a fixed 4.2 model pixels for the whole animation instead of varying with the jump phase; other animations keep the default framing.

## [1.3.4.8] - 2026-11-22

### 中文

#### 🐛 修复

1. **带 Vulkan 后端的 MC 26.2 启动崩溃 (#2029)**：26.2 的早期窗口先以 OpenGL 渲染，游戏复用该窗口创建 Vulkan surface 时在 vkCreateAndroidSurfaceKHR 处崩溃；此前关闭 FML 早期加载屏（fml.toml 的 earlyWindowControl）仅限 26.3+，更早版本还会删除已存在的关闭键、恢复默认 true。现改为按「带 Vulkan 后端」判定（经 VulkanCheckManager.hasVulkanBackend，26.2 起），与启动前 Vulkan 检测共用同一条件；FCLGameLauncher 改为接收版本设置，26.2+ 仅显式选择 OpenGL 后端时保留早期加载屏（模组加载动画），default（无法判断游戏实际后端）与 vulkan 时写入 earlyWindowControl = false，LauncherHelper 传入当前 VersionSetting。合并逻辑抽出为 buildFmlTomlContent：关闭键写到文件头部以免落入表作用域，并移除文件中已有的同名键；已有唯一的根作用域关闭键时原样返回，不再改动用户文件排版；内容没有变化时不写盘。新增 FCLGameLauncherTest，覆盖写入、保留排版、表作用域搬迁、旧版本清理等分支。
2. **LWJGL 3.4.1 的 libshaderc 缺少 SPIRV-Tools 符号**：libshaderc 由 SPIRV-Tools 的 opt 组件提供 fuzzer / reducer 选项接口，此前打包进 FCL/libs/lwjgl-3.4.1-natives-release.aar 的 libshaderc.so（arm64-v8a / armeabi-v7a / x86 / x86_64 四个 ABI）在构建时裁掉了 spvFuzzerOptions*（创建与销毁、随机种子、重放范围、启用全部 pass 等）与 spvReducerOptions* 系列符号，加载该库时会因符号未找到失败。现重新构建 natives aar 补齐这些符号（arm64-v8a 的 libshaderc.so 由 8.6MB 增至 8.9MB），并同步刷新 app_runtime/lwjgl/3.4.1/version（1793255575983 → 1795229008840）：SplashActivity 解包运行环境时按该版本号比对，已安装的旧 3.4.1 natives 会在下次启动自动重新解压，无需清除数据。影响 DefaultLauncher 中按游戏 LWJGL 版本选用 3.4.1 的版本（≥3.4.1，即 26.x 系列）。

3. **Cleanroom 0.7.x（SDL 输入）返回游戏后鼠标按键卡在按下状态 (#2023)**：Cleanroom 0.7.x 的窗口与输入改由 SDL 承载，其按键分发按事件窗口 ID 过滤；FCL 的虚拟光标坐标在捕获态累加视角增量后可越出 SDL 窗口，SDL 据此清除鼠标焦点，按键事件的窗口 ID 随之变为 0 并被整条丢弃，按下事件的释放丢失后游戏按键绑定停在按下状态。现 CallbackBridge 新增 sdlCursorX/sdlCursorY，把 SDL 通道下发的绝对坐标收敛进窗口范围（[0, 宽/高 - 1]），相对增量原样下发；JVMActivity.onWindowFocusChanged 新增 notifySdlWindowFocus，经 SDLActivity.nativeFocusChanged 把窗口焦点转交 SDL，使 Cleanroom 失焦时释放仍按下的输入、Display.isActive() 反映真实焦点；resetInputState 的 SDL 鼠标键复位改为逐位补发释放——SDL 的 Android 后端按新旧按钮掩码的差量换算按钮，一次性清零只会补发其中一个按钮的释放。

4. **远古 Alpha 版本被误判为愚人节版本并触发 Vulkan 检测 (#2028)**：远古版本 jar 没有 version.json 时，GameVersion 从 Minecraft.class 常量池读取版本串，原先只归一化了 "Beta " 前缀，Alpha 版本保留为 "Alpha v1.0.17_04" 无法按版本号解析，落为未知版本：版本列表据此按愚人节版本显示愚人节图标，启动时又因未知版本比较结果恒为最大而误判为 26.2+ 触发 Vulkan 检测。现 GameVersion 新增 normalizeOldVersion，把 "Alpha v" 前缀归一化为 "a" 前缀（a1.0.17_04）、"Beta " 归一化为 "b" 前缀（b1.7.3）；GameVersionNumber.isAprilFools 对 Special.isUnknown() 返回 false；VulkanCheckManager.hasVulkanBackend 对无法识别的版本按不带 Vulkan 后端处理。

5. **11w49a~12w01a 快照无法启动 (#2033)**：fixLang 的语言键归一化起点此前为 1.1，Beta 1.1 的首个快照 11w49a 起语言代码已改为 zh_CN 形式的大写后缀，但该区间版本号小于 1.1，被提前 return 跳过，语言设置未被归一化导致无法正常启动。现起点改为 11w49a。

6. **Vulkan 启动校验重复检测且提示信息不完整**：显式选择 OpenGL 后端时不再经过 Vulkan 检测，直接启动；缓存判定不支持时不再重复执行检测，改为按已缓存结论弹出警告，并提示可在版本设置中将图形后端切换为 OpenGL、改用内置的 MobileGlues 渲染器。检测结果为 null（无缺失项可展示）时改用不含明细的新文案 vulkan_check_launch_warning_cached，避免以空列表格式化旧文案；VulkanCheckDialog 在 Vulkan 完全不可用时追加 vulkan_check_gl_alternative 提示。新增两个字符串资源。

7. **SDL 手柄 HID 管理器在 libSDL3 加载前被创建**：HIDDeviceManager 的 native 方法由 libSDL3 的 JNI_OnLoad 动态注册，库未加载时调用会抛 UnsatisfiedLinkError。acquireHIDDeviceManager 不再在 prepareSurface 中兜底调用，改在 libSDL3 加载后创建；SDL 上下文为空时以最后绑定的 Activity 兜底，保证 Controlify 强制启用的 HIDAPI 正常初始化。

#### 🔧 其他

1. **内置版本列表更新**：versions.txt 新增 26.3-rc-1~3、26.4-snapshot-1~7 与 2.0 三个愚人节版本（2.0_purple / 2.0_red / 2.0_blue）。

### English

#### 🐛 Bug Fixes

1. **Launch crash on MC 26.2 with the Vulkan backend (#2029)**: The early window of 26.2 renders with OpenGL first, and when the game reuses that window to create the Vulkan surface it crashed in vkCreateAndroidSurfaceKHR; previously disabling the FML early loading screen (earlyWindowControl in fml.toml) was limited to 26.3+, and older versions even deleted an existing disabled key and restored the default true. It is now decided by "has a Vulkan backend" (through VulkanCheckManager.hasVulkanBackend, from 26.2), sharing the same condition as the pre-launch Vulkan check; FCLGameLauncher now receives the version settings, and on 26.2+ keeps the early loading screen (the mod loading animation) only when the OpenGL backend is explicitly selected, writing earlyWindowControl = false for default (the game's actual backend cannot be determined) and vulkan, with LauncherHelper passing in the current VersionSetting. The merge logic was extracted into buildFmlTomlContent: the disabled key is written at the top of the file so it does not land in any table scope, existing keys of the same name are removed, a file that already has a single root-scope disabled key is returned unchanged without touching the user's layout, and nothing is written when the content did not change. A new FCLGameLauncherTest covers writing, layout preservation, moving out of table scope and cleanup for older versions.
2. **libshaderc in LWJGL 3.4.1 missing SPIRV-Tools symbols**: libshaderc exposes the fuzzer/reducer option interfaces from SPIRV-Tools' opt component, but the libshaderc.so shipped in FCL/libs/lwjgl-3.4.1-natives-release.aar (arm64-v8a, armeabi-v7a, x86 and x86_64) had the spvFuzzerOptions* (create/destroy, random seed, replay range, enable all passes, ...) and spvReducerOptions* symbols stripped at build time, so loading the library failed on the missing symbols. The natives aar was rebuilt with these symbols (libshaderc.so for arm64-v8a grows from 8.6MB to 8.9MB), and app_runtime/lwjgl/3.4.1/version was refreshed (1793255575983 -> 1795229008840): SplashActivity compares the runtime assets against that version, so the old 3.4.1 natives already installed are unpacked again on the next launch without clearing data. Affects versions that pick LWJGL 3.4.1 by the game's LWJGL version in DefaultLauncher (>=3.4.1, i.e. the 26.x series).

3. **Mouse buttons staying pressed after returning to the game with Cleanroom 0.7.x (SDL input) (#2023)**: Cleanroom 0.7.x hands its window and input to SDL, whose key dispatch filters events by window ID; FCL's virtual cursor position accumulates look deltas in the captured state and can leave the SDL window, so SDL clears the mouse focus and the key events' window ID becomes 0 and the whole event is dropped, losing the release of the press so the in-game binding stays pressed. CallbackBridge gained sdlCursorX/sdlCursorY, clamping the absolute coordinates sent over the SDL channel into the window range ([0, width/height - 1]) while relative deltas pass through unchanged; JVMActivity.onWindowFocusChanged gained notifySdlWindowFocus, forwarding window focus to SDL through SDLActivity.nativeFocusChanged so Cleanroom releases still-pressed input on focus loss and Display.isActive() reflects the real focus; the SDL mouse-button reset in resetInputState now sends releases bit by bit — SDL's Android backend derives buttons from the difference between the old and new button mask, so clearing the mask in one go only emits the release of one button.

4. **Ancient Alpha versions mistaken for April Fools versions and triggering the Vulkan check (#2028)**: When an ancient version jar has no version.json, GameVersion reads the version string from the Minecraft.class constant pool; only the "Beta " prefix was normalized, so Alpha versions stayed as "Alpha v1.0.17_04", could not be parsed by version number and became unknown versions — the version list showed the April Fools icon for them, and at launch the unknown version compared as the maximum, so it was mistaken for 26.2+ and triggered the Vulkan check. GameVersion now has normalizeOldVersion, turning the "Alpha v" prefix into "a" (a1.0.17_04) and "Beta " into "b" (b1.7.3); GameVersionNumber.isAprilFools returns false for Special.isUnknown(); VulkanCheckManager.hasVulkanBackend treats unrecognized versions as having no Vulkan backend.

5. **11w49a~12w01a snapshots failing to launch (#2033)**: fixLang's language-key normalization started at 1.1, but from 11w49a (the first Beta 1.1 snapshot) language codes already use the uppercase zh_CN form while those versions compare below 1.1 and were skipped by the early return, so the language setting was left unnormalized and the game failed to launch. The threshold is now 11w49a.

6. **Repeated Vulkan checks and incomplete prompts at launch**: Explicitly selecting the OpenGL backend now skips the Vulkan check and launches directly; when the cache says unsupported, the check is no longer run again and a warning based on the cached result is shown instead, pointing to switching Graphics Backend to OpenGL in version settings and launching with the built-in MobileGlues renderer. When the result is null (no missing dependencies to show), the new string vulkan_check_launch_warning_cached without details is used instead of formatting the old text with an empty list; VulkanCheckDialog appends the vulkan_check_gl_alternative hint when Vulkan is entirely unavailable. Two new string resources were added.

7. **SDL gamepad HID manager created before libSDL3 was loaded**: HIDDeviceManager's native methods are registered dynamically by libSDL3's JNI_OnLoad, so calling them before the library is loaded throws UnsatisfiedLinkError. acquireHIDDeviceManager no longer runs from prepareSurface as a fallback but is created after libSDL3 is loaded; when the SDL context is null it falls back to the last bound Activity, so the HIDAPI that Controlify force-enables still initializes.

#### 🔧 Other

1. **Built-in version list update**: versions.txt gained 26.3-rc-1~3, 26.4-snapshot-1~7 and the three 2.0 April Fools versions (2.0_purple / 2.0_red / 2.0_blue).

## [1.3.4.7] - 2026-11-17

### 中文

#### ✨ 新功能

1. **按键编辑撤销/恢复 (#1991)**：编辑模式左抽屉底部新增固定操作区（menu_left.xml 的 edit_history_bar，列表改为 weight=1，操作区在列表之外不随滚动），撤销/恢复按钮在对应栈为空时半透明置灰禁用。历史由 ViewManager 新增持有的 EditHistory（Kotlin 类）维护，按控件组做整组快照、撤销/恢复两栈，最多保留 30 条；每次控件级编辑（增删控件、拖动/缩放写回数据、跨组复制或移动、样式修改）在守卫通过后、改数据前记录受影响组的当前状态。快照不持有 ControlButtonData/ControlDirectionData 实例，只保存 id、文字、样式引用、位置尺寸与事件的拷贝，回放时重新构造数据实例——数据实例会在样式对象上注册监听，快照复用实例会让被丢弃的数据被样式对象长期引用；也不走 clone()（clone 会重新生成 id 且深拷贝 style，快照需保留 id 并保持 style 为共享引用）。跨组移动作为单条历史同时记录来源组与目标组，内部增删不各自记录，否则撤销一次会落在「两边都没有该控件」的中间态。撤销/恢复后按组用改动前的视图 id 集合（ViewManager.collectGroupViewIds 捕获）摘除并重渲染受影响视图，摘除范围取改动前 ∪ 改动后的 id 并集（撤销「添加/复制」时新增控件 id 已不在现数据里，仅按现数据圈定会漏摘）；不在当前渲染目标中的组（隐藏参考组等）只恢复数据，待下次渲染生效。控件组被删除或切换控制器（controllerProperty 监听）后引用失效的条目在撤销/恢复时自动跳过，切换控制器直接清空历史。删除控件与整表替换前调用 ControlButtonData/ControlDirectionData 新增的 detachStyleListener() 断开样式监听；控件组删除确认文案补充「此操作无法撤销」。

#### 🐛 修复

1. **编辑已保存的按键/方向样式时崩溃 (#2018)**：AddButtonStyleDialog / AddDirectionStyleDialog 的草稿样式 name 属性（方向样式还包括内部 buttonStyle / rockerStyle）在对话框内绑定到了输入控件，确认时却把同一个对象直接交给样式注册表，注册表中保存的就是绑定对象；之后编辑该样式时 setAll 写入绑定属性会抛 A bound value cannot be set 而崩溃。现确认时回调 style.clone() 的副本，绑定不再随对象泄漏到数据层。
2. **超大 pack.png 资源包图标导致启动器崩溃 (#2015)**：pack.png 的尺寸不受游戏约束，此前 BitmapFactory.decodeByteArray 按原尺寸解码，超大图标会产生数百 MB 的位图，资源包列表绘制时报 Canvas: trying to draw too large 直接崩溃。现 ResourcePack.kt 新增 decodeIcon：先以 inJustDecodeBounds 读出尺寸边界，再按 2 的幂 inSampleSize 降采样到不超过 160px（列表图标 40dp 按 4x 屏换算）后解码，尺寸边界无效时返回 null。
3. **主题色透明度为 0 时进度条、滑条等状态控件不可见 (#2016)**：主题派生色 dkColor / ltColor 会随 colorAlpha 一起透明，透明度调到 0 时进度条与滑条不可见（进度与滑块 tint 用 dkColor），动态岛轮廓、输入框背景选中态、数字滑条的加减按钮与填充段同样消失。现 FCLProgressBar、FCLSeekBar、FCLDynamicIsland、FCLEditText、FCLNumberSeekBar 均改用不受透明度设置影响的 opaqueDkColor；并新增 ThemeDataTest.opaqueColorsIgnoreAlphaSetting 回归测试，固定 alpha=0 时 dkColor / ltColor 全透明而 opaqueColor / opaqueDkColor / opaqueLtColor 仍为不透明。
4. **自定义驱动缺失时 Vulkan 检测误报已加载**：自定义驱动由 liblinkerhook 在首次 vkCreateInstance 时才拦截系统 libvulkan 装载，检测侧此前仅以「加载器句柄可用」判定自定义驱动生效，驱动缺失（驱动命名空间创建失败、DRIVER_LIB 不存在等）时仍会误报。现 hook.c 新增 driverLoadState（0 未尝试 / 1 成功 / 2 失败）并经 fcl_linkerhook_driver_state 导出，vulkan_checker 通过 dlsym 读取，新增 resolve_custom_driver 统一判定实际生效的驱动：hook 失效或驱动加载失败时按系统加载器处理并输出带原因的警告日志，vkCreateInstance 失败路径同样输出真实驱动信息；同时修正 driverNs 为空时直接调用 linker_ns_dlopen 的空指针风险。
5. **整合包描述对话框换行符不生效**：RemoteModpackPage / LocalModpackPage 一律以 Html.fromHtml 解析整合包描述，纯文本描述中的换行符被当作空白吞掉，整段描述挤成一行。现 ModpackPage 新增 formatDescription：先把 \r\n / \r 统一为 \n，描述含 HTML 标签时按原样解析，纯文本则把换行转成 <br> 再解析。

### English

#### ✨ New Features

1. **Undo/redo for control editing (#1991)**: The left drawer in edit mode gained a fixed action bar at the bottom (edit_history_bar in menu_left.xml; the list is switched to weight=1 so the bar stays outside the scrolling list), with undo and redo buttons that are dimmed and disabled when the corresponding stack is empty. History is kept by a new EditHistory Kotlin class owned by ViewManager: whole control-group snapshots in undo and redo stacks, capped at 30 entries; every control-level edit (adding/removing controls, dragging or resizing written back to the data, cross-group copy or move, style changes) records the affected groups' current state after the guard passes and before the data is modified. Snapshots do not hold ControlButtonData/ControlDirectionData instances — only the id, text, style reference, position/size and event copies — and data instances are rebuilt on replay: data instances register listeners on style objects, so reusing an instance in a snapshot would make style objects keep referencing discarded data; clone() is not used either (it regenerates the id and deep-copies the style, while snapshots must keep the id and share the style reference). A cross-group move is recorded as a single history entry covering both the source and target groups, with the inner add/remove not recorded separately, otherwise one undo would land in the intermediate state where the control is in neither group. After undo/redo the affected views are detached and re-rendered per group using the view-id set captured before the change by ViewManager.collectGroupViewIds, taking the union of the ids before and after the change (when undoing an "add/copy", the new control's id is no longer in the current data, so scoping by the current data alone would leave its view behind); groups that are not in the current render targets (such as hidden reference groups) only have their data restored and take effect on the next render. Entries whose references went stale because the group was deleted or the controller was switched are skipped automatically during undo/redo, and switching controllers (controllerProperty listener) clears the history outright. ControlButtonData/ControlDirectionData gained detachStyleListener(), called before a control is removed or the data table is replaced; the control-group deletion confirmation now also notes that the operation cannot be undone.

#### 🐛 Bug Fixes

1. **Crash when editing saved button or direction styles (#2018)**: The draft style's name property (plus the inner buttonStyle / rockerStyle for direction styles) in AddButtonStyleDialog / AddDirectionStyleDialog is bound to the dialog's input controls, but confirming handed the very same object to the style registry, so the registry stored the bound object; editing that style afterwards made setAll write to bound properties and threw "A bound value cannot be set", crashing. Confirming now passes a style.clone() copy, so the bindings no longer leak into the data layer.
2. **Oversized pack.png resource pack icons crashing the launcher (#2015)**: pack.png dimensions are not constrained by the game, and BitmapFactory.decodeByteArray decoded at full size, so a very large icon produced a bitmap of hundreds of MB and drawing the resource pack list failed with "Canvas: trying to draw too large", crashing outright. ResourcePack.kt now has decodeIcon: it first reads the bounds with inJustDecodeBounds, then downsamples with a power-of-two inSampleSize until the image fits within 160px (the 40dp list icon at a 4x screen) and decodes, returning null when the bounds are invalid.
3. **Progress bars and sliders invisible when the theme alpha is 0 (#2016)**: The derived theme colors dkColor / ltColor fade with colorAlpha, so at alpha 0 the progress bar and slider disappeared (their progress and thumb tints use dkColor), and the dynamic island outline, text field background selected state, and the number seek bar's plus/minus buttons and filled segment vanished as well. FCLProgressBar, FCLSeekBar, FCLDynamicIsland, FCLEditText and FCLNumberSeekBar now use opaqueDkColor, which is not affected by the alpha setting; a new ThemeDataTest.opaqueColorsIgnoreAlphaSetting regression test pins that at alpha 0 dkColor / ltColor are fully transparent while opaqueColor / opaqueDkColor / opaqueLtColor stay opaque.
4. **Vulkan detection falsely reporting the custom driver as loaded when it is missing**: liblinkerhook only intercepts the system libvulkan's driver load at the first vkCreateInstance, but the check used to treat "the loader handle is available" as the custom driver being active, so a missing driver (driver namespace creation failed, DRIVER_LIB absent, etc.) was still reported as loaded. hook.c now records driverLoadState (0 not attempted / 1 success / 2 failure) exported through fcl_linkerhook_driver_state, which vulkan_checker reads via dlsym; a new resolve_custom_driver judges the driver that actually took effect, falling back to the system loader with a warning log stating the reason when the hook is inactive or the driver failed to load, and the vkCreateInstance failure path reports the real driver as well; the null-pointer risk of calling linker_ns_dlopen with a NULL driverNs is also fixed.
5. **Line breaks not taking effect in the modpack description dialog**: RemoteModpackPage / LocalModpackPage parsed every modpack description with Html.fromHtml, so line breaks in plain-text descriptions were swallowed as whitespace and the whole description ended up on a single line. ModpackPage now has formatDescription: it normalizes \r\n / \r to \n, parses the description as-is when it contains HTML tags, and otherwise converts the line breaks to <br> before parsing.

## [1.3.4.6] - 2026-11-12

### 中文

#### ✨ 新功能

1. **每版本渲染器覆盖 (#1975)**：渲染器设置此前是全局（或版本特定设置）单值，多个版本使用不同渲染器时每次切换都要进设置页反复改；现支持按版本覆盖——Profile 新增 rendererOverrides 映射（版本 id → 渲染器 id），随配置 JSON 持久化、独立于「启用游戏特定设置」；启动解析单点接入 getLaunchOptions，优先级为 覆盖 > 特定设置 > 全局；版本列表页左下角新增渲染器入口，打开「渲染器覆盖」对话框，列出当前配置的全部版本逐行下拉指定渲染器，默认「跟随设置」（即不覆盖）；存在覆盖时从其他位置（全局设置页、版本特定设置页、长按启动）修改渲染器会弹遮蔽提示，提供「更新覆盖 / 清除覆盖 / 保留覆盖」三选项——全局设置页仅检测当前选中版本，并与既有「该版本启用独立设置」提示合并展示；长按启动被遮蔽提示打断时不自动启动，选择更新/清除覆盖后沿用本次选择继续启动；覆盖指向已卸载或禁用的渲染器时视同无覆盖（启动解析不再回落默认渲染器），对话框打开时顺手清除失效覆盖并落盘；遮蔽提示选择取消时回滚本次已写入版本设置的渲染器，避免放弃启动仍残留修改
2. **游戏内 DEBUG 分类新增「启动进度遮罩」开关 (#2005)**：游戏菜单设置新增 showLaunchProgress（默认开启，随菜单设置持久化）——开启时启动显示遮罩背景与进度圈（既有默认行为），关闭后启动不再显示遮罩，游戏画面自首帧直接显示；顺带修复日志窗自动显示的首帧误判：GameMenu 现记录 onGraphicOutput 置位的 graphicOutput 标志作为「游戏已渲染首帧」的阶段判断依据，日志窗显隐切换仅在首帧渲染前即时生效，首帧渲染后切换开关不再打断当前状态

#### ⚡ 优化

1. **任务列表任务行增删改为批量刷新 (#2010)**：TaskDialog 任务列表此前每个任务行的增删事件都立即全量刷新 ListView，高速下载时任务行高频变动导致整页卡顿；现任务行增删改为 100ms 批量合并刷新，高频变动一帧只刷一次；页面释放（release）时先摘除任务监听再清理批量刷新队列，避免摘除前窗口期入队的操作在释放后触发刷新
2. **启动解包内置 jar 前按 .sha1 比对跳过重复释放**：assets 内置 jar（MioLaunchWrapper.jar、MioLibPatcher.jar）新增随包 .sha1 校验文件（构建脚本注册 updateBuiltinJarSha1 任务自动生成续期），启动解包前先比对目标文件摘要，一致则跳过释放，二次启动不再重复写盘
3. **移除运行环境解压时对小文件的人为延时**：RuntimeUtils 解压运行环境的循环中，对 ≤20KB 的小文件每次人为 sleep 25ms 的逻辑删除（历史遗留的进度展示平滑手段），解压耗时回归真实 IO

#### 🐛 修复

1. **微软账户重新登录等待授权期间允许取消，退出登录页面后对话框卡死 (#2013)**：OAuthAccountLoginDialog 触发重新登录后立即禁用了取消按钮，等待设备码授权期间（可能长达数分钟）既不能取消也不能离开，退出登录页面后对话框卡死；现等待授权期间保留取消按钮，点击即取消进行中的登录任务并静默关闭对话框（不弹错误）；授权超时（NoSelectedCharacterException）同样静默关闭；登录失败弹出错误对话框后，确认按钮恢复可用，可直接重试
2. **Controlify 需重连手柄才能直通（同步 ZalithLauncher2 PR #2204）**：SDL 的 Android 后端初始化设备扫描受 3 秒节流且跨 SDL_Quit 不重置，游戏启动时可能错过已连接的手柄、或残留上一局的失效设备；标准流程中由 SDLActivity.onCreate 创建的 HIDDeviceManager（USB/蓝牙插拔广播接收器与 hidapi 通道）在本项目的启动路径中缺失，而 Controlify 强制启用 HIDAPI，缺少它时 hid_init 静默失败；现 SdlBridge 在 JNI 就绪后立即主动同步一次 SDL 设备列表（与实际设备的差异直接转为热插拔事件，保证 Controlify 初始发现可用），手动 acquire HIDDeviceManager（进程级仅创建一次，其广播接收器在退出游戏后仍存活以持续感知插拔），并注册系统 InputManager 输入设备监听，手柄插拔时主动同步 SDL 设备列表
3. **无法启动 Minecraft 13w16a~13w23b 快照 (#2002)**：这批快照缺少非英语语言的外部语言资源包，启动前写入 lang（语言）设置后游戏会卡在 Mojang 加载界面；现该区间快照不再写入 lang，历史已写入的 lang 一并重置为默认英语；同时 has_custom_resolution 特性标志增加版本门控——1.6（快照 13w25a）之前的版本不支持自定义分辨率参数，不再注入。参考 HMCL（https://github.com/HMCL-dev/HMCL/commit/087b2b678d51782f0d6bd64db8a2acd7608c8ee7）
4. **运行环境安装失败无法定位原因 (#2011)**：RuntimeFragment 安装失败时弹窗仅显示 error.toString()，异常 message 可能为空（如 ROM 层 IO 错误）导致无从排查；现按组件名记录 SEVERE 级日志并在弹窗展示完整调用栈
5. **游戏内按键投影阴影 (#2007 #2008)**：悬浮于游戏画面上的自定义按键因 elevation 绘制投影阴影，视觉上多出一圈模糊黑边；现 ControlButton 置空 outline（ViewOutlineProvider 返回空轮廓），按键不再投影阴影，elevation 仅保留按键堆叠 z 序
6. **主界面版本卡片长方形图标被压扁**：版本卡片图标此前以 background 方式承载，30dp×30dp 固定尺寸会将长方形 icon 拉伸变形；现改用 setImageDrawable + fitCenter 等比缩放，任意比例图标不再压扁（无版本时的默认草方块图标同步修正）
7. **HMCL/MultiMC 整合包启动 NPE**：LauncherHelper Kotlin 化时对 createCompletionTask 误加了非空处理，而 HMCL/MultiMC 类型整合包无补全任务、provider 返回 null，启动直接崩溃；现恢复可空约定，null 时不加入任务列表
8. **渲染器覆盖对话框行内下拉框撞色**：对话框内 FCLSpinner 的 autoTint 与对话框固定背景撞色（对比色文字看不清），行内 Spinner 关闭自动文字着色

### English

#### ✨ New Features

1. **Per-version renderer overrides (#1975)**: Renderer settings were previously a single global (or per-instance) value, forcing repeated trips into the settings page whenever versions using different renderers were switched; overrides are now supported per version — Profile gained a rendererOverrides map (version id → renderer id), persisted with the config JSON and independent of "Enable per-instance settings"; launch resolution hooks into getLaunchOptions at a single point with the priority override > per-instance setting > global; a new renderer entry at the bottom-left of the version list opens a "Renderer Overrides" dialog listing every version in the current config with a per-row dropdown to assign a renderer, defaulting to "Follow settings" (no override); when an override exists and the renderer is changed elsewhere (global settings page, per-instance settings page, or long-press launch), a masking prompt offers "Update override / Clear override / Keep override" — the global settings page only checks the currently selected version and merges the prompt with the existing "this version uses independent settings" notice; when long-press launch is interrupted by the prompt it does not auto-launch, and choosing to update/clear the override continues the launch with the newly chosen renderer; an override pointing to an uninstalled or disabled renderer is treated as no override (launch resolution no longer falls back to the default renderer), and the overrides dialog clears stale overrides and persists when opened; choosing "Cancel" on the masking prompt rolls back the renderer just written into the version's settings, so abandoning the launch leaves no leftover changes
2. **"Launch progress overlay" toggle under the in-game DEBUG category (#2005)**: The game menu settings gained showLaunchProgress (on by default, persisted with the menu settings) — when on, the launch shows the overlay background and progress spinner (the existing default behavior); when off, no overlay is shown and the game screen appears directly from the first frame; also fixed the first-frame misdetection in the log window's auto-show logic: GameMenu now records a graphicOutput flag set by onGraphicOutput as the "game has rendered its first frame" stage marker, log window visibility switches only take effect immediately before the first frame is rendered, and toggling after the first frame no longer interrupts the current state

#### ⚡ Improvements

1. **Task-list rows are now refreshed in batches (#2010)**: The TaskDialog task list used to refresh the whole ListView immediately on every task-row add/remove event, and high-speed downloads' frequent row changes made the page janky; task-row add/remove is now merged into 100ms batch refreshes so frequent changes only refresh once per frame; on release, task listeners are detached before the batch queue is cleared, so operations queued during the window before detaching cannot trigger a refresh after release
2. **Unpacking built-in jars at launch now skips files already released via .sha1 comparison**: The built-in jars in assets (MioLaunchWrapper.jar, MioLibPatcher.jar) now ship with .sha1 checksum files (generated and renewed automatically by the new updateBuiltinJarSha1 build task); before unpacking, the target file's digest is compared and identical files are skipped, so subsequent launches no longer rewrite them
3. **Removed the artificial delay for small files during runtime extraction**: The loop unpacking the runtime environment in RuntimeUtils used to sleep 25ms for every file of ≤20KB (a legacy trick to smooth the progress display); removed, so extraction time now reflects real IO

#### 🐛 Bug Fixes

1. **Cancellation is now allowed while waiting for authorization during Microsoft account re-login, fixing the dialog getting stuck after leaving the login page (#2013)**: OAuthAccountLoginDialog disabled the cancel button as soon as re-login started, so during the device-code authorization wait (which can take minutes) there was no way out and the dialog got stuck after leaving the login page; the cancel button now stays available while waiting, and tapping it cancels the in-progress login task and closes the dialog silently (no error dialog); authorization timeouts (NoSelectedCharacterException) also close silently; after a failed login shows the error dialog, the confirm button becomes available again so the login can be retried directly
2. **Controlify requiring a controller reconnection before direct input worked (synced from ZalithLauncher2 PR #2204)**: SDL's Android backend throttles its initial device scan by 3 seconds and does not reset that across SDL_Quit, so at game start it could miss already-connected controllers or keep stale devices from the previous session; the HIDDeviceManager (USB/Bluetooth hotplug broadcast receiver and hidapi channel) that SDLActivity.onCreate normally creates was missing from this project's launch path, and since Controlify force-enables HIDAPI, hid_init failed silently without it; now SdlBridge proactively syncs the SDL device list once right after JNI setup (any difference from the actual devices is turned into hotplug events directly, so Controlify's initial discovery works), acquires the HIDDeviceManager manually (created once per process, its broadcast receiver staying alive after leaving the game to keep sensing hotplugs), and registers a system InputManager device listener that syncs the SDL device list on controller plug/unplug
3. **Minecraft snapshots 13w16a~13w23b failing to launch (#2002)**: This batch of snapshots lacks the external language resource packs for non-English languages, so writing the lang (language) setting before launch made the game hang on the Mojang loading screen; these snapshots no longer get lang written, and any lang already written historically is reset to default English; the has_custom_resolution feature flag is also version-gated — versions before 1.6 (snapshot 13w25a) do not support custom resolution arguments and no longer receive them. Reference: HMCL (https://github.com/HMCL-dev/HMCL/commit/087b2b678d51782f0d6bd64db8a2acd7608c8ee7)
4. **Runtime installation failures were impossible to diagnose (#2011)**: When a runtime component failed to install, RuntimeFragment's dialog only showed error.toString(), and since an exception's message can be empty (e.g. ROM-level IO errors), there was nothing to go on; the failure is now logged at SEVERE level under the component's name and the dialog shows the full stack trace
5. **In-game control buttons casting a shadow (#2007 #2008)**: Custom buttons floating over the game screen drew a projection shadow because of their elevation, adding a blurry dark edge; ControlButton now sets an empty outline (a ViewOutlineProvider returning an empty outline) so buttons no longer cast shadows, while elevation keeps only the buttons' stacking order
6. **Main-screen version card icons squashed when non-square**: The version card icon was previously carried as a background drawable, so the fixed 30dp×30dp size stretched non-square icons out of shape; it now uses setImageDrawable with fitCenter proportional scaling, so icons of any aspect ratio are no longer squashed (the default grass-block icon shown with no version selected is fixed the same way)
7. **HMCL/MultiMC modpacks failing to launch with an NPE**: When LauncherHelper was migrated to Kotlin, createCompletionTask was mistakenly treated as non-nullable, but HMCL/MultiMC modpacks have no completion task and the provider returns null, crashing at launch; the nullable contract is restored and null results are simply not added to the task list
8. **Color clash of the inline dropdowns in the renderer overrides dialog**: The dialog's FCLSpinner auto text tinting clashed with the dialog's fixed background (contrast-colored text was unreadable); the inline spinners now disable automatic text coloring

## [1.3.4.5] - 2026-11-07

### 中文

#### ✨ 新功能

1. **文件下载并行续传 (#1960)**：单流读循环新增并行续传钩子，复用 BMCLAPI 慢速节点切换同款的 10 秒速度窗口——单连接持续低于 128KB/s 且剩余量按当前速度还需超过一个窗口时，自动切换多连接分块拉取剩余区间，突破网盘直链等按连接数限速的慢速源（修复 Cleanroom alist 镜像 50KB/s 下载缓慢）；触发前零额外请求，快服务器完全不受影响。链路：1 字节 Range 探测（核对 206 响应与总大小，不支持则维持单流）→ 剩余区间按 ≥2MB/块均分最多 8 连接 → 按绝对偏移 FileChannel 写入同一临时文件（保留已完成前缀）→ 复用原有落盘/ZIP 校验/缓存流程；分块读超时放宽至 30 秒且在 resolveConnection 之后设置（按连接限速的服务器数据间歇性滴流，常规 10 秒会反复掐断正常工作的分块连接）；分块失败按轮次统一重试（retry 轮 + 轮间退避），续传请求从已写偏移发 Range 只补未完成区间；全局进度 = 已完成前缀 + Σ(分块已写偏移)，严格单调，修复分块重试重复计字节把进度顶破 100% 导致整轮报废、进度条反复跑满清零的问题；BMCLAPI 链路原慢速节点切换优先级不变（同命中时仍优先换节点，仅末次尝试由并行接管）；并行续传完成后按最终文件重算校验摘要，修复带完整性校验或 BMCLAPI 兜底哈希的下载触发并行后校验必失败的问题
2. **整合包补全自动恢复前弹窗确认 (#1990)**：整合包版本每次启动都会执行补全任务，清单内缺失的文件（含被用户主动删除/更新的模组）会被静默装回，无任何提示；现启动补全前先本地探测将被恢复的缺失文件，非空则弹窗列出，可选「继续补全 / 跳过本次 / 不再自动补全」——跳过本次下次启动再询问，不再自动补全持久化到版本设置（版本设置中可随时改回）；探测按 Provider 类型分派并用具体 TypeToken 重读清单（规避 ModpackConfiguration<?> 通配反序列化得到 LinkedTreeMap 的坑），清单源与各补全任务对齐（Curse 读版本根目录 manifest.json、Modrinth 读 modrinth.index.json、Mcbbs/Server 读 modpack.cfg），清单缺失或 Server 的 fileApi 为空时与补全任务同样空转、不弹窗，任何探测异常兜底返回空表，绝不阻断启动
3. **皮肤模型设置菜单改双指点击触发，新增点击音效**：主界面皮肤模型设置菜单的触发方式由双击改为双指点击（两指几乎同时按下且未移动才触发，避免与旋转/缩放手势冲突），首次使用时显示引导提示「双指点击皮肤模型打开设置菜单」；点击模型新增音效反馈，可在皮肤设置中关闭

#### ⚡ 优化

1. **启动流程重构为协程驱动 (#1877)**：LauncherHelper 迁移至 Kotlin，启动流程由多层 thenComposeAsync 任务链改为单个协程线性执行（版本解析 → mod 扫描 → Java 检查 → 依赖补全 → 解包内置 jar → 登录 → 启动前检查 → 主线程拉起 JVMActivity）；检查与登录弹窗改为挂起式 awaitChoice / awaitLoginChoice，协程取消时一并关闭停留的弹窗；认证失败可反复重试，重试期间保留微软登录进度；启动弹窗以六阶段任务列表展示，阶段按实际进入顺序打勾，跳过依赖补全时不错位；fclcore 任务（游戏文件与整合包补全、GameVerificationFixTask）经 runTracked 接入 TaskExecutor，复用弹窗下载进度展示，协程取消与执行器取消双向级联；TaskDialog 换绑执行器或重设阶段列表时摘除旧监听并释放旧列表，避免监听与视图树残留

#### 🐛 修复

1. **输入法双倍抬升画面致黑屏、软键盘开关需点两次 (#1997)**：三个相关但独立的问题一并修复——(a) 画面抬升与放大镜遮挡高度改读 IME insets 真值（共用 getImeOccludedHeight 工具），矮键盘不再漏判、悬浮键盘（inset 为 0）不再误抬，API 26–29 无专用通道沿用原可视区估算；(b) SDL 编辑框固定左上角 1px、忽略游戏传入的文本输入区域矩形，焦点不再落在键盘覆盖区，系统不再平推窗口，消除「系统平推 + JVMActivity 画面平移」叠加的双倍抬升黑屏（偶发性源于编辑框位置随呼出方漂移）；(c) 接通移植时丢失的 notifyImeVisibilityChanged 真实显隐上报（JVMActivity 布局回调轮询），SdlImeController 缓存标志不再漂移，软键盘开关恢复一次点击生效，「通道关闭时 IME 自行弹出强制按回」安全网随之生效
2. **背景图息屏启动后比例拉伸**：背景图原先按加载时刻定格的视图尺寸裁出固定 Bitmap，息屏启动等视图尺寸变化后比例错误；新增 CenterCropDrawable 在绘制时按当前 bounds 实时等比缩放居中裁剪，旋转、折叠等尺寸变化场景同样保持正确比例（ImageUtil.loadInto 移除 Glide）
3. **版本列表切换选中版本时异常动画**：条目入场动画原先在整行重绑时无条件重播，切换选中版本的局部刷新（PAYLOAD_CONTENT 重绑）会让可见条目整体横滑一遍；现入场动画每个条目视图只播一次（tag 标记），并关闭列表 itemAnimator，避免局部刷新被 DefaultItemAnimator 转成 move 动画表现为整列上下弹跳

### English

#### ✨ New Features

1. **Parallel download resumption (#1960)**: The single-stream read loop gained a parallel-resumption hook reusing the same 10-second speed window as BMCLAPI's slow-node switching — when one connection stays under 128KB/s and the remaining data would take more than one window at the current speed, the remaining range is automatically split into chunks fetched over multiple connections, breaking through per-connection speed caps of slow sources such as net-disk direct links (fixes the 50KB/s downloads from the Cleanroom alist mirror); no extra requests are made before triggering, and fast servers are completely unaffected. The chain: a 1-byte Range probe (verifying the 206 response and total size, falling back to a single stream if unsupported) → the remaining range split into chunks of ≥2MB each over up to 8 connections → written by absolute offset into the same temp file with FileChannel (preserving the completed prefix) → the existing finalize/ZIP-check/cache flow reused; chunk read timeouts are relaxed to 30 seconds and set after resolveConnection (per-connection-capped servers trickle intermittently, and the regular 10-second timeout would repeatedly kill working chunk connections); failed chunks are retried uniformly per round (retry round + inter-round backoff), and resumption requests send Range from the written offset to fetch only unfinished ranges; global progress = completed prefix + Σ(chunk written offsets), strictly monotonic, fixing chunk retries double-counting bytes and pushing progress past 100%, which scrapped the whole round and made the progress bar repeatedly fill and reset; BMCLAPI's slow-node switching keeps its priority (still preferred when both trigger, with parallel takeover only on the last attempt); after parallel resumption completes, the checksum is recomputed over the final file, fixing downloads with integrity checks or BMCLAPI fallback hashes always failing once parallel was triggered
2. **Confirmation dialog before modpack auto-restore (#1990)**: Modpack versions run a completion task on every launch that silently reinstalls files missing from the manifest (including mods the user deliberately deleted or updated) with no prompt; a pre-launch local check now lists the files that would be restored and shows a confirmation dialog when non-empty, with three options — "Continue" (restore as usual), "Skip this time" (asked again on the next launch), or "Never auto-restore" (persisted into version settings, changeable anytime); the check dispatches by provider type and re-reads the manifest with concrete TypeTokens (avoiding the LinkedTreeMap pitfall of wildcard ModpackConfiguration<?> deserialization), aligned with each completion task's manifest source (Curse reads manifest.json in the version root, Modrinth reads modrinth.index.json, Mcbbs/Server read modpack.cfg); a missing manifest or an empty Server fileApi idles just like the completion task and shows no dialog, and any check failure falls back to an empty list, never blocking launch
3. **Skin model settings menu now opens with a two-finger tap, with a new tap sound**: The main-screen skin model's settings menu is now triggered by a two-finger tap instead of a double-click (two fingers pressed nearly simultaneously without moving, avoiding conflicts with rotate/zoom gestures), with a first-use guide hint "Tap with two fingers on the skin model to open its settings"; tapping the model now plays a sound effect that can be turned off in the skin settings

#### ⚡ Improvements

1. **Launch flow refactored to be coroutine-driven (#1877)**: LauncherHelper was migrated to Kotlin and the launch flow changed from a multi-layer thenComposeAsync task chain to a single coroutine executing linearly (version resolution → mod scan → Java check → dependency completion → unpacking built-in jars → login → pre-launch checks → launching JVMActivity on the main thread); check and login dialogs became suspending awaitChoice / awaitLoginChoice, closing leftover dialogs when the coroutine is cancelled; authentication failures can be retried repeatedly, keeping Microsoft login progress across retries; the launch dialog shows a six-stage task list with stages checked off in actual entry order, staying aligned even when dependency completion is skipped; fclcore tasks (game file and modpack completion, GameVerificationFixTask) are wired into the TaskExecutor via runTracked, reusing the dialog download-progress display with two-way cancellation cascading between coroutine and executor; TaskDialog detaches old listeners and releases old lists when re-binding an executor or resetting stages, avoiding listener and view-tree leftovers

#### 🐛 Bug Fixes

1. **Input method shifting the screen up twice (black screen) and the keyboard toggle needing two taps (#1997)**: Three related but independent issues fixed together — (a) the screen shift and magnifier occlusion height now read the true IME insets (via a shared getImeOccludedHeight utility), so short keyboards are no longer missed and floating keyboards (0 inset) no longer shift the screen, while APIs 26–29 without the dedicated channel keep the old visible-area estimate; (b) the SDL input field is pinned to a 1px point at the top-left, ignoring the text input rectangle passed by the game, so focus no longer lands under the keyboard, the system no longer pans the window, and the "system pan + JVMActivity shift" double-shift black screen is gone (the intermittency came from the field's position drifting depending on who opened the keyboard); (c) the notifyImeVisibilityChanged true-visibility reporting lost during the port is reconnected (polled from JVMActivity layout callbacks), so SdlImeController's cached flag no longer drifts, the keyboard toggle works on the first tap again, and the "force Enter when the channel is off but the IME pops up by itself" safety net takes effect
2. **Background image stretched after launching with the screen off**: The background was cropped into a fixed Bitmap at the view size frozen at load time, so the ratio broke after size changes such as launching while the screen had been off; the new CenterCropDrawable scales and center-crops proportionally to the current bounds at draw time, staying correct across rotation, folding and other size changes (Glide removed from ImageUtil.loadInto)
3. **Abnormal animation when switching the selected version in the version list**: The per-item entrance animation used to replay unconditionally on every full rebind, so the partial refresh from switching the selected version (PAYLOAD_CONTENT rebinding) made all visible items slide horizontally as a whole; the entrance animation now plays once per item view (marked with a tag), and the list's itemAnimator is disabled so partial refreshes are no longer turned into move animations by DefaultItemAnimator, which showed as the whole list bouncing vertically

## [1.3.4.4] - 2026-11-02

### 中文

#### ✨ 新功能

1. **游戏放大镜 (#1981)**：输入法激活且遮挡超过约三分之一游戏画面时，提供放大镜窗口查看被遮挡区域——开启「输入时默认弹出放大镜」时直接弹出（宽为屏幕 60%），否则显示放大镜按钮手动打开，同一次输入中手动关闭后不再自动弹出；该开关可在游戏右侧菜单与放大镜设置面板中切换（手动打开时重置自动收起状态，避免输入法动画抖动将其收回）；取样区域按「视口 × 适配比 ÷ 缩放」等比计算，缩放为 1 时为整帧概览，任意放大即裁切并可拖动平移（平移带 0.5 阻尼，小窗口内更易定位），游戏自定义分辨率过小时同样等比不拉伸；画面回读按 33ms 节流、打开时强制捕获，白色 3dp 圆角描边（foreground 绘制，不被画面覆盖）标示当前为放大画面
2. **SFPEW 改造为兼容层组合模式 (#1983)**：SFPEW（SimpleFPEWrapper）官方定位是 OpenGL 固定管线（FPE）兼容包装层而非完整驱动，此前作为独立渲染器与 gl4es/Zink/MobileGlues 并列可选属定位误用；现移除独立 SFPEW 渲染器条目，改为叠加在真实后端之上的兼容层——内置渲染器按已知行为硬编码，默认叠加，仅自带 FPE/完整 GL 的 Krypton Wrapper、Holy GL4ES、VGPU、Kopper Zink 不叠加；外部渲染器插件由渲染器选择对话框左下角新增的「高级设置」页控制（「SFPEW 兼容层（渲染器插件）」全局开关与 SFPEW_RELAXED_CONTEXT 均默认关闭，即严格模式）；启动链路注入 `SFPEW_LAYER=1` 与 `SFPEW_EGL=POJAVEXEC_EGL`（后端与底座 EGL 同源），`${gl_lib_name}` / `SDL_OPENGL_LIBRARY` 换为包装层路径，游戏 GL 符号经 LWJGL libname 从 SFPEW 句柄解析；native 桥按 SFPEW 宿主集成指引将 eglMakeCurrent/eglSwapBuffers 路由进包装层（记录上下文切换、swap 前清空立即模式批次），解析失败回落系统 EGL，进程退出先 drain 再销毁上下文；装有自实现 FPE 模拟的模组（Angelica/Actinium，仅统计启用中的模组）时整层自动跳过并记录检测日志；版本门控按组合后能力修正——层启用时跳过渲染器最低版本警告（最高版本限制保留，层不扩展渲染器的现代 GL 上限），渲染器列表中无版本边界的内置渲染器显示「全部版本」，未声明版本的插件仍显示「未知」
3. **SFPEW 自动选择 EGL Context 模式**：SFPEW 升级至 26.11-dev，导出面从 5 个符号扩展为完整 EGL（CreateContext/ChooseConfig/GetDisplay/Initialize/Sync 等）；兼容层启用时 eglCreateContext/eglDestroyContext 一并经包装层解析，建上下文与销毁上下文同源（与 makeCurrent/swap 解析成功绑定，避免包装层创建、底座销毁的所有权错配，失败回落底座入口），SFPEW 由此可逐上下文自动选择 Context 模式；`SDL_EGL_LIBRARY` 同步指向包装库，SDL 的 EGL 栈整体经包装层
4. **内置 MobileGlues 升级至 2.0.1，新增 MultiDraw 方案排序配置**：替换四 ABI 的 libmobileglues.so；借助 SFPEW 兼容层补齐旧版固定管线（1.8.9 实测可跑），移除 1.17 最低版本限制与名称中的「1.17+」，同时不再声明最高版本，渲染器列表显示「全部版本」；渲染器设置新增「方案排序」配置类型，对齐 MG 2.0.1 上游 settings.cpp 的 6 个 multidraw 配置键——全局 multidrawOrder（原生 / 原生 EXT、multiindirect、multibasevertex、multiarrays、indirect、basevertex、逐条绘制、计算着色器，越靠前越优先，运行中某方案失效时按此顺序向后回退）与 Arrays/Elements/ElementsBaseVertex/ArraysIndirect/ElementsIndirect 五个函数级异常条目（默认关闭跟随全局；启用时快照当前全局排序作为独立排序，此后不再跟随），界面为可折叠编号列表 + 上移/下移，已保存的排序自动规整（剔除未知项、去重、缺项按默认顺序补尾）；启动合并配置时函数级条目显式关闭则从 config.json 摘除残留键交还全局排序，从未配置则不触碰（保留手动编辑与 MG 自管值）；enableANGLE 默认值由 1 改为 0，对齐 MG 2.0.1 起的缺省语义 DisableIfPossible

#### ⚡ 优化

1. **NeoForge 相关文件支持 CurseForge CDN 镜像候选（同步 HMCL #7092）**：新增 neoforged.forgecdn.net 镜像——NeoForge 元数据请求改用「原地址 + 镜像地址」双候选；maven.neoforged.net 的 installer.jar 与库文件下载在官方源与 BMCLAPI 下载源下均追加 forgecdn 候选（`/releases/` 路径按下载源优先级在官方源与 BMCLAPI 间排序）
2. **过滤模组中文名中的 Emoji（同步 HMCL #7077）**：模组/整合包翻译数据（addon/mod.csv、modpack.csv）的中文名列移除 Emoji（如「玉 🔍」→「玉」、「Kiwi 🥝」→「Kiwi」），英文名列保持不变

#### 🐛 修复

1. **MultiMC 整合包启动崩溃 (#1984)**：meta.multimc.org 对 net.neoforged 等加载器的 Json-Patch 以旧式 minecraftArguments 承载全套标准参数与加载器附加项，导入合并后版本 json 同时存在旧式 minecraftArguments 与新式 arguments.game，启动时两代格式各拼一遍并再补一份默认分辨率参数，--gameDir/--username/--width 等重复出现，ModLauncher 直接抛出 MultipleArgumentsForOptionException；DefaultLauncher 改为两代格式互斥（旧式非空时只拼旧式并补一次默认分辨率参数，否则走新式），已导入的实例无需重新导入即可正常启动；导入时合成参数按基座格式选择承载方式——1.13+ 新式基座剥离官方标准占位参数对、仅以新式参数承载加载器附加项（显式指定具体值的参数视为有意覆盖，原样保留），1.13 以下旧式基座保持完整 minecraftArguments 整体覆盖，确保老版 Forge/LiteLoader 的 --tweakClass 等参数不丢失
2. **整合包版本特定设置无法被用户关闭**：两处锁死——每次刷新版本都对含 modpack.cfg 的版本无条件开启特定设置，用户关闭后下次刷新即被覆盖回来；版本设置页对整合包版本直接禁用「启用游戏特定设置」开关。现仅在首次检测（尚无 fclversion.cfg）时自动开启，已有设置文件则尊重用户选择，新装/外部导入的整合包行为不变，开关恢复可用；「版本隔离」开关保持禁用（整合包的模组加载依赖版本目录下的 mods，放开会直接导致整合包损坏），显示值改为恒为开启，避免关闭特定设置后显示全局设置的「关闭」而实际仍强制隔离造成误导
3. **键盘开关状态与输入法真实显隐不同步**：经输入法自带按键收起键盘后，游戏内键盘开关仍停留在开启状态，再次呼出需点两次；现 Android 11+ 按系统 WindowInsets 真实值判断键盘可见性，更低版本按可视区域高度估算（与 JVMActivity 画面上推同源同阈值），布局回调中检测到键盘出现后又消失且输入框仍有焦点时，认定输入法自行收起，走统一清理（清空输入、隐藏、焦点与指针捕获交还游戏视图）；呼出期间加闩锁防止动画过程误判
4. **绑定控件组显隐对话框显示异常 (#1982)**：列表区由固定 320dp 改为按权重自适应，内容少时收紧、超出屏幕时收缩列表区，小屏横屏下确认/取消按钮始终可见；允许返回键关闭对话框，避免被困；条目下拉框关闭自动文字着色、继承默认文字色，修复亮色模式下文字与白底对比度不足
5. **「使用系统Vulkan驱动」开关无动画 (#1993)**：切换该开关会触发列表全量重绑，复用重绑发生在 detach 状态下，对开关重复设置相同状态时走进 SwitchCompat 的吸附分支，取消滑块动画、直接跳变；现仅对随开关显隐的自定义驱动行做局部插入/移除刷新，开关行不再重绑，并在状态一致时跳过 setChecked，防御其他全量刷新路径

#### ➖ 移除

1. **MultiMC 整合包导出功能**：导出类型选择页移除 MultiMC 选项及对应导出任务；导入侧不受影响——安装任务、清单解析与启动参数修复（#1984）均原样保留，HMCL 等外部工具导出的 MultiMC 整合包仍可正常导入

### English

#### ✨ New Features

1. **Game magnifier (#1981)**: When input is active and the input method covers more than about a third of the game screen, a magnifier window shows the covered area — with "Show Magnifier by Default While Typing" enabled it pops up directly (60% of the screen width); otherwise a magnifier button opens it manually, and once dismissed it won't auto-show again during the same input session; the toggle is available in the in-game right menu and the magnifier's settings panel (opening it manually resets the auto-dismiss state so the input method's animation jitter doesn't close it again); the sampled area is computed proportionally as viewport × fit scale ÷ zoom — zoom 1 shows the whole frame, any zoom in crops and allows drag-to-pan (with 0.5 damping for easier positioning in the small window), and it stays undistorted even when the game's custom resolution is very small; frame readback is throttled to 33ms with a forced capture on open, and a white 3dp rounded outline (drawn as a foreground so the frame doesn't cover it) marks the magnified view
2. **SFPEW reworked into a compatibility-layer composition model (#1983)**: SFPEW (SimpleFPEWrapper) is officially an OpenGL fixed-function pipeline (FPE) compatibility wrapper rather than a full driver, so offering it as a standalone renderer alongside gl4es/Zink/MobileGlues was a misuse; the standalone SFPEW renderer entry was removed and it now stacks on top of the actual backend as a compatibility layer — built-in renderers are hardcoded by known behavior: layered by default, except Krypton Wrapper, Holy GL4ES, VGPU and Kopper Zink, which ship their own FPE/full GL; external renderer plugins are controlled from a new "Advanced" page at the bottom-left of the renderer selection dialog (both the "SFPEW compatibility layer (renderer plugins)" global toggle and SFPEW_RELAXED_CONTEXT default to off, i.e. strict mode); the launch chain injects `SFPEW_LAYER=1` and `SFPEW_EGL=POJAVEXEC_EGL` (backend and base EGL from the same source), swaps `${gl_lib_name}` / `SDL_OPENGL_LIBRARY` for the wrapper path, and resolves the game's GL symbols from the SFPEW handle via the LWJGL libname; following SFPEW's host integration guide, the native bridge routes eglMakeCurrent/eglSwapBuffers through the wrapper (recording context switches and flushing immediate-mode batches before swap), falling back to the system EGL when resolution fails and draining before destroying contexts on process exit; the whole layer is skipped automatically (with a detection log) when a mod with its own FPE emulation (Angelica/Actinium, only enabled mods count) is installed; version gating now reflects the combined capability — with the layer enabled the renderer's minimum-version warning is skipped (the maximum-version limit stays, since the layer doesn't raise the renderer's modern GL ceiling), built-in renderers without version bounds show "All versions" in the renderer list, and plugins without declared versions still show "Unknown"
3. **SFPEW chooses the EGL context mode automatically**: SFPEW was updated to 26.11-dev, expanding its exported surface from 5 symbols to full EGL (CreateContext/ChooseConfig/GetDisplay/Initialize/Sync, etc.); with the layer enabled, eglCreateContext/eglDestroyContext are also resolved through the wrapper so contexts are created and destroyed by the same side (tied to successful makeCurrent/swap resolution to avoid the wrapper creating a context the base destroys, falling back to the base entry points on failure), which lets SFPEW choose the context mode per context automatically; `SDL_EGL_LIBRARY` now points to the wrapper as well, routing SDL's entire EGL stack through it
4. **Built-in MobileGlues upgraded to 2.0.1, with configurable MultiDraw strategy ordering**: libmobileglues.so was replaced for all four ABIs; with the SFPEW compatibility layer supplying the legacy fixed-function pipeline (1.8.9 verified to run), the 1.17 minimum version and the "1.17+" in its name were removed and no maximum version is declared anymore, so the renderer list shows "All versions"; renderer settings gained an "ordered strategy" config type matching the 6 multidraw keys of MG 2.0.1's upstream settings.cpp — the global multidrawOrder (Native / Native EXT, multiindirect, multibasevertex, multiarrays, indirect, basevertex, Draw One by One, Compute Shader; higher strategies are preferred and failed strategies fall back in this order at runtime) plus five per-function exception entries for Arrays/Elements/ElementsBaseVertex/ArraysIndirect/ElementsIndirect (off by default, following the global order; when enabled they snapshot the current global order as an independent order and stop following it), presented as a collapsible numbered list with move up/down, and saved orders are normalized automatically (unknown items dropped, duplicates removed, missing items appended in default order); when merging the config at launch, explicitly disabled per-function entries have their leftover keys removed from config.json to hand control back to the global order, while never-configured entries are left untouched (preserving hand edits and MG-managed values); the enableANGLE default changed from 1 to 0 to match the DisableIfPossible default semantics since MG 2.0.1

#### ⚡ Improvements

1. **CurseForge CDN mirror candidate for NeoForge-related files (synced from HMCL #7092)**: Added the neoforged.forgecdn.net mirror — NeoForge metadata requests now use both the original and the mirror URL as candidates; installer.jar and library downloads from maven.neoforged.net gain a forgecdn candidate under both the official and BMCLAPI download sources (for `/releases/` paths the official source and BMCLAPI are ordered by the download source's priority)
2. **Emoji filtered out of mod Chinese names (synced from HMCL #7077)**: Emoji were removed from the Chinese-name column of the mod/modpack translation data (addon/mod.csv, modpack.csv) — e.g. "玉 🔍" → "玉", "Kiwi 🥝" → "Kiwi" — while the English-name column is unchanged

#### 🐛 Bug Fixes

1. **MultiMC modpacks crashing on launch (#1984)**: meta.multimc.org's Json-Patch for loaders such as net.neoforged carries the full set of standard arguments plus loader extras in the legacy minecraftArguments, so after import the merged version json had both legacy minecraftArguments and modern arguments.game; at launch both generations were concatenated, plus another copy of the default resolution arguments, duplicating --gameDir/--username/--width and more, and ModLauncher threw MultipleArgumentsForOptionException; DefaultLauncher now treats the two formats as mutually exclusive (when legacy arguments are present only they are used, plus the default resolution arguments once; otherwise the modern arguments are used), so already-imported instances launch normally without re-importing; at import time, the synthesized arguments now pick their carrier by the base format — for 1.13+ modern bases the official standard placeholder argument pairs are stripped and only the loader extras are carried as modern arguments (arguments with explicit concrete values are treated as intentional overrides and kept as-is), while pre-1.13 legacy bases keep the full minecraftArguments as a whole override, so arguments such as --tweakClass for old Forge/LiteLoader are not lost
2. **Version-specific settings of modpack versions could not be turned off**: Two locks — every version refresh unconditionally enabled per-instance settings for versions containing modpack.cfg, so turning them off was overwritten on the next refresh; and the version settings page disabled the "Enable per-instance settings" switch outright for modpack versions. They are now enabled automatically only on first detection (when no fclversion.cfg exists yet), the user's choice is respected once a settings file exists, newly installed/externally imported modpacks behave as before, and the switch is usable again; the "Isolate Working Directory" switch stays disabled (modpack mod loading depends on the mods folder inside the version directory, so allowing it would break the modpack outright), and its displayed value is now always on, avoiding the misleading global "off" value shown after turning per-instance settings off while isolation was still enforced
3. **Keyboard toggle out of sync with the input method's actual visibility**: After closing the keyboard with the input method's own key, the in-game keyboard toggle stayed on and reopening it required two taps; keyboard visibility is now determined from the system WindowInsets on Android 11+ and estimated from the visible display height on older versions (same source and threshold as JVMActivity's screen shift), and when a layout callback detects that the keyboard appeared and then disappeared while the input field still has focus, it is treated as closed by the input method and goes through the unified cleanup (clearing input, hiding, and returning focus and pointer capture to the game view); a latch during opening prevents misjudgment mid-animation
4. **Control-group visibility binding dialog layout issues (#1982)**: The list area changed from a fixed 320dp to weighted sizing — it shrinks to fit when content is short and gives way when the screen runs out, so the confirm/cancel buttons stay visible on small landscape screens; the back key can now close the dialog so users don't get stuck; item dropdowns no longer auto-tint their text and inherit the default text color, fixing poor text contrast against the white background in light mode
5. **"Use System Vulkan driver" switch toggling without animation (#1993)**: Toggling it triggered a full list rebind while the reused row was detached, and setting the same checked state again hit SwitchCompat's snap branch, cancelling the thumb animation so it jumped instantly; now only the custom driver row that shows/hides with the switch is inserted/removed locally, the switch row itself is no longer rebound, and setChecked is skipped when the state is unchanged to guard other full-refresh paths

#### ➖ Removals

1. **MultiMC modpack export**: The MultiMC option and its export task were removed from the export type selection page; importing is unaffected — the install task, manifest parsing and launch argument fix (#1984) are all kept, so MultiMC modpacks exported by external tools such as HMCL still import normally

## [1.3.4.3] - 2026-10-30

### 中文

#### ✨ 新功能

1. **内置 MobileGlues 与 SimpleFPEWrapper 渲染器 (#1971)**：新增两个内置渲染器——MobileGlues（走 `POJAV_RENDERER=opengles3_mobileglues`，`MG_DIR_PATH` 指向应用私有目录）与 SimpleFPEWrapper（走 `POJAV_RENDERER=opengles3_sfpew`，SFPEW_RELAXED_CONTEXT 单线程单上下文优化默认开启）；内置渲染器列表行尾新增齿轮入口，支持配置环境变量与 MobileGlues 全量运行时选项（enableANGLE、enableNoError、angleDepthClearFixMode、customGLVersion、maxGlslCacheSize、三扩展开关、FSR1 超分等），启动时仅把显式配置过的键合并写入 `files/mobileglues/config.json`（保留 MG 自管键）经 `MG_DIR_PATH` 生效；环境变量对话框支持可选说明文字渲染；顺带加固 gl_bridge 对 `LIBGL_ES` 缺省的空值处理（原 `strtol(NULL)` 在 gl_init_context SEGV）
2. **皮肤 3D 预览恢复体素化实心第二层（复刻 3D Skin Layers）**：1.3.4.2 回归 GLES 渲染器时第二层退化为 OverlayExtrusion 边缘挤出（仅 0.5px 侧壁），3D 皮肤层开关开/关几乎无差别；现恢复体素化实现——第二层每个全不透明像素（alpha=255）生成六面贴图立方体，相邻面剔除、UV 内缩 1/4096 防渗色、头 1.05/四肢 1.02 缩放校正，并增补方向光照（环境光 0.70 + 漫反射 0.42）；两遍绘制：体素层先画写深度，第二层零厚度面片后画（关深度写）仅呈现半透明像素；开关关闭时第二层整体回落平面；slim 模型切换同步重建手臂体素层
3. **控件编辑跨组能力 (#1763)**：单控件跨组复制/移动——编辑栏新增「跨组」按钮，先选复制/移动再从目标组列表点选执行（复制生成新控件 id，移动保留 id 并先删后加避免同 id 双渲染）；控件组合并——控件组编辑对话框新增「把该组控件合并到其他组」，全部控件转移至目标组（保留控件 id），原组保留但清空，双方数据未加载时自动按需加载；多组同看同改——左侧编辑菜单新增「跨组编辑」开关（默认关闭），开启后参考组（ghost）控件开放选中/拖动/缩放/编辑，视图持有归属组真实数据对象引用，改动直接写入归属组；绑定控件组显隐指定状态——绑定对话框逐组四态（不绑定/按下切换/按下显示/按下隐藏），绑定串以 `id:show` / `id:hide` 后缀扩展，旧配置向后兼容

#### ⚡ 优化

1. **OSMesa 剥离为渲染器插件 (#1959)**：移除随包内置的 libOSMesa_8/81、libvirgl_test_server、libvirglrenderer_1 与内置 Freedreno/VirGL 渲染器条目，OSMesa 改由 FCLRendererPlugin 插件提供，保留全部原生加载通路并为插件渲染器补全 VIRGL_TEST_SERVER / VTEST_SOCKET_NAME / MESA_GLSL_CACHE_DIR 运行时路径；顺带修复插件渲染器三处 native 缺陷——dlsym_OSMesa 优先读 `LIB_MESA_NAME`（裸库名 dlopen 在类加载器命名空间下搜不到插件目录致 SIGSEGV）、virglMakeCurrent 的 OSMesa 颜色缓冲误传 libc setbuffer 函数地址（bionic API23+ 声明，首帧 flush 写只读代码页 SIGSEGV，改为按保存的宽高分配真实缓冲区）、virgl_ensure_framebuffer 先分配后释放（calloc 失败时保留旧缓冲并返回 NULL，避免 OOM 时向 OSMesaMakeCurrent 传 NULL）

#### 🐛 修复

1. **版本列表切换版本异常跳动 (#1974)**：三处跳动源一并修复——分类 Tab 栏 scrollFlags 含 enterAlways|snap，点按条目的微小纵向漂移即触发嵌套滚动，AppBarLayout 展开又 snap 回弹致整列表上下窜动（改为仅 scroll，上滑仍可收起）；diff 内容变化返回 null payload 触发整行重绑与交叉淡出/入场动画重播，一次刷新可见条目集体横滑闪烁（改为 PAYLOAD_CONTENT 局部重绑，复用 ViewHolder 只刷数据字段无动画）；render 定位选中项在已可见时仍拽动视口（改为仅不可见时才滚动）
2. **Cleanroom 原版音效全失 (#1969/#1980)**：两处独立根因——jsound 桥接每次后端调用都 alcMakeContextCurrent 抢占进程全局 current 并清空调用线程 TLS，paulscode 线程上的 AL 调用全部落进桥接 context（source ID 失效），其自身 context 被判孤儿遭 OpenAL Soft 1.25+ alcCloseDevice 隐式销毁后静默切换 No Sound，现改走 alcSetThreadContext 线程局部激活（守卫式 enter/leave 保存还原旧 TLS current，无扩展兜底路径同样保存/还原全局 current）；Cleanroom 替换 destroy() 后 AL.create() 在 alcDevice 为空时崩溃，更新 lwjgl-openal.jar 补充 alcDevice 判空
3. **26.4 快照 JNA 5.19.1 启动崩溃**：`jna.boot.library.path` 落空后 JNA 从 MC jar 抽取 glibc 版 libjnidispatch.so，在 Android 上 dlopen 必崩；fetch-jna.sh 版本范围扩展到 5.19.1（官方 AAR 为 natives 正源），assets 补齐 5.19.1 当前架构 natives（version 哈希随新产物自动更新触发重装），并新增 JnaNatives 兜底——assets 快路径缺失时从阿里云/华为/repo1 下载 jna AAR 提取对应架构库到 RUNTIME_DIR/jna/<版本>/
4. **BMCLAPI 无显式校验值下载报 NoSuchFileException**：1.3.4.2 慢速节点切换功能引入的 FileDownloadTask 兜底校验在 close() 里重读 temp 文件，但 FileUtils.moveFile（copy 后删除源文件）在校验前已把 temp 删除，BMCLAPI 链路且无显式 IntegrityCheck 的下载（如 OptiFine 安装）在文件成功落位后 100% 报错，并随重试反复完整重下仍失败；改为 getContext 创建增量 MessageDigest、write() 边写边喂、close() 直接比对内存摘要，零额外 I/O 且与 integrityCheck 路径同构
5. **主题背景偶发绘制崩溃**：Glide 加载的 centerCrop 产物位图归位图池所有，视图 detach、同视图再次加载或 trimMemory 池回收时被 recycle，而背景仍被视图持续绘制，主线程抛 "Canvas: trying to use a recycled bitmap"；改为复制自持位图后再设背景，MainActivity/Splash/ThemeEngine.applyBackground/GameMenu 四处调用点一并修复
6. **Actinium 标题界面把窗口设成 0×0**：GLFW 拦截非正尺寸窗口调用，不再向下游传递非法尺寸
7. **下载页条目透出侧滑收藏按钮**：主题色透明度<100% 时 SwipeMenuLayout 垫底的收藏按钮透出；关闭态隐藏菜单层（INVISIBLE 保测量）
8. **用户协议/隐私页链接隐形**：链接色与主题色背景同色时不可见；改为按背景亮度取主色的暗/亮变体
9. **MioLibPatcher 系统信息报错**：内置 MioLibPatcher 所带 oshi-core-ffm 7.x 在 bionic 缺 utmpx 符号，SystemReport 三组信息报错；符号桩兜底 + HAS_UDEV 直置

### English

#### ✨ New Features

1. **Two new built-in renderers: MobileGlues and SimpleFPEWrapper (#1971)**: MobileGlues (via `POJAV_RENDERER=opengles3_mobileglues`, with `MG_DIR_PATH` pointing at the app's private directory) and SimpleFPEWrapper (via `POJAV_RENDERER=opengles3_sfpew`, with the SFPEW_RELAXED_CONTEXT single-thread/single-context optimization on by default); a gear entry was added at the end of each built-in renderer row, opening configuration for environment variables and the full set of MobileGlues runtime options (enableANGLE, enableNoError, angleDepthClearFixMode, customGLVersion, maxGlslCacheSize, three extension toggles, FSR1 upscaling, etc.) — at launch only explicitly configured keys are merged into `files/mobileglues/config.json` (MG-managed keys are preserved) and applied via `MG_DIR_PATH`; the environment-variable dialog now renders an optional description line; also hardened gl_bridge against an empty `LIBGL_ES` (the previous `strtol(NULL)` SEGV'd in gl_init_context)
2. **The 3D skin preview restored its voxelized solid second layer (replicating 3D Skin Layers)**: When 1.3.4.2 returned to the GLES renderer, the second layer had degraded to OverlayExtrusion edge extrusion (only 0.5px side walls), making the 3D skin layer toggle nearly indistinguishable on/off; the voxelized implementation is restored — every fully opaque pixel (alpha=255) of the second layer generates a six-face textured cube with adjacent-face culling, UV inset of 1/4096 against color bleeding, and head 1.05 / limbs 1.02 scale correction, plus directional lighting (ambient 0.70 + diffuse 0.42); two draw passes: the voxel layer draws first writing depth, then the second layer's zero-thickness faces draw with depth writes off, showing only translucent pixels; with the toggle off the second layer falls back to flat; slim-model switching rebuilds the arm voxel layer accordingly
3. **Cross-group capabilities in the control editor (#1763)**: Cross-group copy/move of a single control — a new "cross-group" button in the edit bar, pick copy/move then tap a target group (copy generates a new control id, move keeps the id and deletes-then-adds to avoid double rendering); group merging — the group-edit dialog gains "merge this group's controls into another group", transferring all controls (ids preserved) while keeping the emptied source group, loading either side's data on demand when missing; viewing and editing multiple groups at once — a "cross-group editing" toggle in the left edit menu (off by default) makes reference-group (ghost) controls selectable/draggable/scalable/editable, with views holding real references to the owning group's data so edits write through; binding a control group to show/hide with an explicit state — the bind dialog now offers four states per group (none / toggle on press / show on press / hide on press), encoded as `id:show` / `id:hide` suffixes, backward compatible with old configurations

#### ⚡ Improvements

1. **OSMesa split out into a renderer plugin (#1959)**: The bundled libOSMesa_8/81, libvirgl_test_server and libvirglrenderer_1 and the built-in Freedreno/VirGL renderer entries were removed; OSMesa is now provided by an FCLRendererPlugin, keeping the full native loading path and completing VIRGL_TEST_SERVER / VTEST_SOCKET_NAME / MESA_GLSL_CACHE_DIR runtime paths for plugin renderers; three native defects were fixed along the way — dlsym_OSMesa now prefers `LIB_MESA_NAME` (a bare-soname dlopen can't find the plugin directory under the classloader namespace and SIGSEGVs), virglMakeCurrent no longer passes libc's setbuffer function address as the OSMesa color buffer (declared since bionic API23+; the first flush wrote to a read-only code page and SIGSEGV'd — now a real buffer is allocated from the saved dimensions), and virgl_ensure_framebuffer allocates before freeing (on calloc failure the old buffer is kept and NULL returned, avoiding passing NULL to OSMesaMakeCurrent on OOM)

#### 🐛 Bug Fixes

1. **Version list jumping abnormally when switching versions (#1974)**: Three jump sources fixed together — the category tab bar's scrollFlags included enterAlways|snap, so a tiny vertical drift while tapping triggered nested scrolling and the AppBarLayout expanded then snapped back, bouncing the whole list (now scroll-only; swiping up still collapses it); diff content changes returned a null payload, rebinding whole rows and replaying cross-fade/entry animations so every visible row slid and flickered on each refresh (now PAYLOAD_CONTENT partial rebinds that reuse the ViewHolder and refresh only data fields); render scrolled to the selected entry even when it was already visible (now scrolls only when it's out of view)
2. **Cleanroom losing all vanilla sound (#1969/#1980)**: Two independent root causes — the jsound bridge called alcMakeContextCurrent on every backend call, hijacking the process-global current and clearing the calling thread's TLS, so AL calls on paulscode's thread all landed in the bridge's context (invalidating source IDs) while its own context was orphaned and implicitly destroyed by OpenAL Soft 1.25+'s alcCloseDevice, silently switching to No Sound; activation now goes through alcSetThreadContext (guard-style enter/leave that saves and restores the old TLS current, with the fallback path likewise saving/restoring the global current); and after Cleanroom replaced destroy(), AL.create() crashed on a null alcDevice — lwjgl-openal.jar was updated with the null check
3. **Startup crash on 26.4 snapshots (JNA 5.19.1)**: When `jna.boot.library.path` missed, JNA extracted the glibc build of libjnidispatch.so from the MC jar, which always fails to dlopen on Android; fetch-jna.sh now covers 5.19.1 (the official AAR is the natives source of truth), the assets carry the 5.19.1 natives for the current ABI (the version hash updates with the new artifact to trigger reinstall), and a new JnaNatives fallback downloads the jna AAR from Aliyun/Huawei/repo1 and extracts the matching-architecture library into RUNTIME_DIR/jna/<version>/ when the assets fast path is missing
4. **NoSuchFileException when downloading via BMCLAPI without an explicit checksum**: The FileDownloadTask fallback check introduced with 1.3.4.2's slow-node switching re-read the temp file in close(), but FileUtils.moveFile (copy then delete source) had already removed it, so any BMCLAPI-chain download without an explicit IntegrityCheck (e.g. OptiFine installs) failed 100% of the time after successfully landing, then re-downloaded in full on every retry; the hash is now computed incrementally — a MessageDigest is created via getContext, write() feeds it as data arrives, and close() compares the in-memory digest — with zero extra I/O and the same structure as the integrityCheck path
5. **Occasional theme-background drawing crashes**: The centerCrop bitmap Glide produced belonged to its bitmap pool; on view detach, another load into the same view, or pool recycling during trimMemory it got recycled while the background kept drawing it, throwing "Canvas: trying to use a recycled bitmap" on the main thread; the background is now set from a copied, self-owned bitmap, fixed at all four call sites (MainActivity/Splash/ThemeEngine.applyBackground/GameMenu)
6. **Actinium's title screen setting the window to 0×0**: GLFW now intercepts non-positive window size calls instead of passing them downstream
7. **Download-page items showing the underlying swipe favorite button**: With theme-color opacity below 100%, the favorite button behind SwipeMenuLayout showed through; the menu layer is now hidden in the closed state (INVISIBLE to preserve measurement)
8. **Invisible links on the user agreement/privacy pages**: Link color could match the theme-color background; links now pick a dark/light variant of the primary color based on background luminance
9. **MioLibPatcher system report errors**: The bundled MioLibPatcher's oshi-core-ffm 7.x references utmpx symbols missing on bionic, failing three sections of SystemReport; symbol stubs plus a fixed HAS_UDEV now cover it

## [1.3.4.2] - 2026-10-25

### 中文

#### ✨ 新功能

1. **皮肤 3D 预览回归 GLES 手写模型渲染器**：自历史快照恢复刚体模型渲染器（TextureView + GLES 2.0 + 程序化动画），删除 GLTF 烘焙动画实现与模型资产；动画选择与 3D 皮肤层开关沿用既有 DataStore schema 持久化，移除 GLTF 专属的身体腿部分离开关；新增交互——单击点按压扁（弹簧脉冲）、拖拽松手偏航与俯仰自动回正；顺带补齐旧 GLES 链遗留修复：surface 重建后披风纹理未重传、64x32 旧格式皮肤切页错乱（归一化回写 texture）、初始默认皮肤与模型类型不匹配
2. **「邦友的酒」旋转 Q 弹动画**：匀速自转 + 果冻式压扁回弹（PlayerModel 新增 rootRotationY 自转轴与 rootScaleY/rootScaleXZ 形变通道）；新增坐姿动作——双腿前抬微开随节奏晃动、身体轻微下沉；压扁相位横向拉宽至 1.18，弹起相位恢复原宽不再收窄

#### ⚡ 优化

1. **模组中文名数据重构（同步 HMCL #6987）**：ModTranslations 主线程惰性解析替换为 AddonProjectInfoRegistry（软引用缓存，随用随载）；数据文件由 mod_data.txt 迁移为 addon/mod.csv 新格式（含 modrinthId 列）并新增 modpack.csv 整合包数据；中文搜索、下载页、模组列表、翻译弹窗全链适配
2. **BMCLAPI 慢速节点主动切换**：FetchTask 按 10 秒窗口观测下载速度，预计剩余下载时间超过一个窗口才切换节点且最多两次，避免频繁切换抖动；x-bmclapi-hash 响应头全链收集（FetchTask/GetTask/FileDownloadTask），用于完整性校验并让哈希缓存直接命中，省去为校验而重复下载的开销

#### 🐛 修复

1. **Cleanroom 启动崩溃 (#1962)**：崩溃一——Cleanroom setInitialDisplayMode 硬调 window.size()，SDL3 Android 驱动无 SetWindowSize 回调返回 Unsupported 即崩，sdl_hook 双层拦截（bytehook GOT + dlsym 出口）该调用直接返回成功，尺寸由注入 Surface 决定，调用方经 SDL_GetWindowSize 读回真实值；崩溃二——Cleanroom 自带 lwjgly（LWJGL2 API 层）按含 APPLE 扩展位的 LWJGL 3.4.3 GLCapabilities 编译，被 FCL 排 classpath 最前的定制 3.4.1 lwjgl.jar 遮蔽抛 NoSuchFieldError，对 lwjgly 全量类 javap 枚举字段引用取差集，补齐恰好缺失的 14 个 GL_APPLE_* 扩展布尔
2. **文件多选导入资源包/光影/模组崩溃 (#1961)**：SelectedFile.fileName 对未授权 uri 的 query 解析异常兜底；导入循环内单文件失败只计入失败列表，不再中断整个导入
3. **Android 13 进游戏闪退**：clearFrameRate() 是 API 34 才有的方法，原 TIRAMISU(33) 守卫在 Android 13 上触发 NoSuchMethodError——游戏 Surface 就绪且关闭最高刷新率开关时直接崩溃；现守卫提升到 API 34，API 30~33 改用 setFrameRate(0) 等价清除，顺带修复 Android 11/12 上关闭开关后帧率投票残留
4. **控制器样式编辑不生效 (#1957)**：样式同名注册改为就地更新，修复重载布局后 textSize 等属性修改不生效；样式编辑改为就地更新并让按键数据监听样式属性，修复首次进编辑页改字号不实时刷新
5. **安装器启动异常后空转**：launchAPIInstaller 异常改为回写退出码并自杀进程，"process is bad" 场景快速失败，不再空转重试

#### ➖ 移除

1. **中国大陆地区限制 (#1955)**：移除启动时的网络归属地查询与游戏下载功能的地区禁用逻辑，用户协议文本同步更新

### English

#### ✨ New Features

1. **3D skin preview returned to a hand-written GLES model renderer**: The rigid-body model renderer (TextureView + GLES 2.0 + procedural animations) was restored from a historical snapshot, deleting the GLTF baked-animation implementation and model assets; animation selection and the 3D skin layer toggle keep using the existing DataStore schema, and the GLTF-specific body/leg split toggle was removed. New interactions: tap to squish the model (spring pulse), drag and release to auto-recenter yaw and pitch. Leftover fixes of the old GLES chain were carried over: cape texture not re-uploaded after surface recreation, old-format 64x32 skins rendering misaligned after page switches (normalized write-back to texture), and the initial default skin not matching the model type
2. **New playful "spin jump" Q-bouncy animation**: Constant-speed rotation + jelly-style squash and bounce (PlayerModel gained a rootRotationY spin axis and rootScaleY/rootScaleXZ deformation channels); a new sitting pose — legs raised and slightly apart, swaying with the rhythm while the body sinks a little; the squish phase widens the model horizontally to 1.18x and the bounce phase restores the original width

#### ⚡ Improvements

1. **Mod Chinese-translation data reworked (synced with HMCL #6987)**: The lazily-parsed ModTranslations was replaced by AddonProjectInfoRegistry (soft-reference cache, loaded on demand); the data file moved from mod_data.txt to the new addon/mod.csv format (with a modrinthId column) plus a new modpack.csv for modpacks; the Chinese-name search, download page, mod list, and translation dialogs were adapted across the chain
2. **BMCLAPI slow-node auto-switching**: FetchTask observes download speed over 10-second windows and switches nodes only when the estimated remaining time exceeds one window, at most twice, avoiding switch jitter; the x-bmclapi-hash response header is collected across the whole chain (FetchTask/GetTask/FileDownloadTask) for integrity verification and direct hash-cache hits, saving the re-download otherwise needed for hash verification

#### 🐛 Bug Fixes

1. **Cleanroom startup crash (#1962)**: Crash one — Cleanroom's setInitialDisplayMode calls window.size() directly, and the SDL3 Android driver has no SetWindowSize callback and returns Unsupported, crashing the game; the sdl_hook dual-layer interception (bytehook GOT + dlsym outlet) now returns success for that call, the size is decided by the injected Surface, and callers read the real value back via SDL_GetWindowSize. Crash two — Cleanroom bundles lwjgly (the LWJGL2 API layer) compiled against an LWJGL 3.4.3 GLCapabilities that includes the APPLE extension bits, which got shadowed by FCL's customized 3.4.1 lwjgl.jar placed first on the classpath and threw NoSuchFieldError; field references were enumerated across all lwjgly classes via javap, and the exactly-14 missing GL_APPLE_* extension booleans were added
2. **Crash when importing resource packs/shaders/mods via multi-file selection (#1961)**: SelectedFile.fileName gained a fallback for query-parsing exceptions on unauthorized URIs; a single failed file inside the import loop now only counts toward the failure list instead of interrupting the whole import
3. **Crash when entering the game on Android 13**: clearFrameRate() only exists since API 34, and the old TIRAMISU(33) guard triggered NoSuchMethodError on Android 13 — crashing whenever the game surface was ready and the max-refresh-rate toggle was off; the guard is now raised to API 34 and API 30~33 use an equivalent setFrameRate(0), which also fixes the frame-rate vote lingering after turning the toggle off on Android 11/12
4. **Controller style edits not taking effect (#1957)**: Same-name style registration now updates in place, fixing textSize and other property edits not applying after a layout reload; style editing also updates in place and key data now listens to style properties, fixing font-size changes not refreshing live on first entry to the editor
5. **Installer process idling after a launch failure**: launchAPIInstaller exceptions now write back the exit code and kill the process, failing fast on "process is bad" instead of spinning in retry loops

#### ➖ Removals

1. **Mainland-China region restriction (#1955)**: The network region lookup at startup and the region-based disabling of game downloads were removed; the user agreement text was updated accordingly

## [1.3.4.1] - 2026-10-20

### 中文

#### ✨ 新功能

1. **游戏内全屏显示开关**：右菜单功能分类新增「全屏显示」开关，与启动器设置页的全屏功能同一实现——切换时经 ThemeEngine 更新持久化值并一步应用到当前窗口，后续焦点恢复/onPostResume 会按主题值重放全屏标志，保证与启动器行为一致
2. **自定义 Vulkan 驱动加载泛化**：驱动插件新增可选 meta-data 声明——`driver_lib`（驱动库文件名，缺省 libvulkan_freedreno.so）与 `driver_gpu`（adreno/mali/any，缺省 adreno），旧 Turnip 插件不受影响；linkerhook 按 `DRIVER_LIB` 环境变量加载驱动库，GPU 门控经 `DRIVER_GPU` 判定家族，Adreno 专属路径改为 checkDriverGpuFamily；检测链路 useTurnip 更名 useCustomDriver 并传递完整 Driver（路径/库名/GPU 家族），VulkanCheckRecord 记录 driverLib/driverGpu 参与缓存身份，检测缓存键随更名自动重检一次；由此支持 Mali 平台的 panvk 驱动（库名 libvulkan_panfrost.so）

#### 🐛 修复

1. **关闭 FML 早期加载屏误伤老版本**：上一版无条件写入 `earlyWindowControl = false`，该键在 26.3 以下 Forge 同样生效，导致模组加载进度动画被关；现按游戏版本分流——26.3+ 维持写入（规避 gralloc 互堵 UI 冻死），更早版本不创建 fml.toml 并清除已存在文件中的残留关闭键，恢复早期加载屏
2. **Vulkan 驱动设置改名后全部设置被重置**：useTurnip 更名 useCustomDriver 后旧 DataStore 数据反序列化失败，所有设置回退默认值；现 DataStore 配置忽略未知 key，并为 Vulkan 记录补默认值
3. **收藏页多选操作栏窄屏溢出 (#1938)**：多选操作栏改为两行排布，修复窄屏下按钮溢出屏幕、无法取消多选
4. **内置文件管理器看不到 .minecraft 等隐藏目录 (#1935)**：移除隐藏文件过滤与「显示隐藏文件」开关，始终显示全部文件，修复以「.」开头的目录在添加游戏路径等场景不可见
5. **手柄瞬断后 NPE 崩溃 (#1936)**：手柄瞬间断开后残留事件携带的 device 为 null，事件处理解引用即崩；现判空跳过残留事件

### English

#### ✨ New Features

1. **In-game fullscreen toggle**: The right menu's feature section gains a "Fullscreen display" toggle, sharing the same implementation as the launcher settings page — toggling updates the persisted value through ThemeEngine and applies it to the current window in one step, and subsequent focus restoration/onPostResume replays the fullscreen flags from the theme value, keeping behavior consistent with the launcher
2. **Generalized custom Vulkan driver loading**: Driver plugins gain optional meta-data declarations — `driver_lib` (driver library file name, defaulting to libvulkan_freedreno.so) and `driver_gpu` (adreno/mali/any, defaulting to adreno); existing Turnip plugins are unaffected. The linkerhook loads the driver library via the `DRIVER_LIB` environment variable, GPU gating goes through `DRIVER_GPU` family checks, and the Adreno-specific path became checkDriverGpuFamily. The detection chain renamed useTurnip to useCustomDriver and passes a full Driver (path/lib/gpu family); VulkanCheckRecord now records driverLib/driverGpu as part of the cache identity, and the detection cache re-checks once automatically due to the renamed key. This enables Mali panvk drivers (library name libvulkan_panfrost.so)

#### 🐛 Bug Fixes

1. **FML early-loading window disabled on older MC versions too**: The previous release wrote `earlyWindowControl = false` unconditionally, and the key also takes effect on pre-26.3 Forge, turning off the mod-loading progress animation; the write is now version-gated — 26.3+ keeps it (avoiding the gralloc deadlock that froze the UI), while older versions no longer create fml.toml and clear any leftover disable key from existing files, restoring the early-loading screen
2. **All settings reset after the Vulkan driver setting was renamed**: After useTurnip was renamed to useCustomDriver, old DataStore data failed to deserialize and every setting fell back to defaults; the DataStore config now ignores unknown keys and Vulkan records gained default values
3. **Favorites-page multi-select action bar overflowing on narrow screens (#1938)**: The action bar is now laid out in two rows, fixing buttons overflowing the screen on narrow displays which made it impossible to exit multi-select
4. **Built-in file manager hiding .minecraft and other dot-directories (#1935)**: The hidden-file filter and its "show hidden files" toggle were removed; all files are always shown, fixing dot-prefixed directories being invisible when adding game paths and similar flows
5. **NPE crash after a gamepad momentarily disconnects (#1936)**: Stale events after a momentary disconnect carried a null device and crashed on dereference; they are now skipped on a null check

## [1.3.4.0] - 2026-10-15

### 中文

#### ✨ 新功能

1. **版本列表收藏置顶**：版本条目新增星标收藏按钮（auto_tint 跟随主题），置顶项按收藏顺序前置、其余按真实版本降序；置顶数据按 Profile 隔离持久化（VersionPinManager，并入 AppSettings 总集）；置顶项长按拖拽排序，仅限置顶区间内移动，松手合并回完整置顶列表持久化；主界面长按版本卡快速切换弹窗同步置顶顺序。列表同时改用 DiffUtil 局部刷新：星标/勾选以 payload 局部重绑，收藏与选中切换不再整列重播动画；diff 分发前后锚定视口，收藏/取消收藏时视口纹丝不动，仅数据集变化时才滚动定位选中项；顺带修复 DiffCallback 共用可变列表引用在冷加载快照→重算发射时的越界崩溃
2. **布局复制**：布局管理页新增布局复制功能，复制时弹框编辑信息并生成随机新 id；克隆前补全轻量对象的按键数据，ControlViewGroup/ViewData 克隆改为深拷贝并传递 dataLoaded 标志，修复副本在编辑器中因懒加载失败而不渲染控件组的问题

#### ⚡ 优化

1. **模组管理自动刷新（#1896）**：下载落盘或模组更新后管理页自动重载（ModsChanged 事件流 + 300ms 防抖），扫描期间的变更事件在完成回调比对补扫；ModListPage 重进不再无条件重扫（与最近一次扫描比对）。同批重构将版本列表、下载清单、搜索改为 ViewModel 状态机：快照先发即时渲染 + 后台全量重算；下载清单按 libraryId 跨页面缓存，重进不再重拉远端 manifest，失败时保留同版本旧列表并提供重试入口；模组详情页 pinnedPageId 固定所属模式，修复模组被下到光影包目录；临时页 dismiss 即移除视图，不再留下可误触的淡出期

#### 🐛 修复

1. **26.3+ 部分模组启动时 UI 冻死**：NeoForge 12 移除了 `-Dfml.earlyprogresswindow` 属性通道（FMLConfig 只读 config/fml.toml），旧旗子失效；早期加载屏的 ANGLE/Vulkan 渲染线程在启动扫描期反复分配 gralloc 缓冲，与启动器 UI 的 present 在 vendor gralloc 进程共享锁上互堵，RenderThread 出不了帧导致整个 UI 冻结直至 ANR；现 generateOptionsTxt 无条件行级合并 fml.toml 写入 `earlyWindowControl = false`（键置文件头部避免落表作用域，其余用户配置保留）
2. **SDL 渲染下运行时调整窗口尺寸后画面黑边与点击错位**：SDL 窗口不消费 GLFW 窗口事件，游戏内调整分辨率后视图尺寸不变、SizeChanged 不触发，viewport 与 buffer 尺寸脱节；统一收敛到 SdlBridge.syncResolution 同步窗口与渲染尺寸，并统一渲染窗口尺寸计算、恢复 surface 复用分支的渲染状态
3. **强制分辨率 letterbox 黑边错位**：改由布局回调驱动并按父容器实测尺寸计算，不再依赖可能过期的静态布局快照
4. **SDL 模式下外置键盘无法在游戏内输入文本**：SDL 渲染路径（MC 26.3+）不注册 GLFW 字符回调，文本唯一通道是 SDL 文本输入通道，而该通道只接收 IME 提交，外置键盘按键不会被合成文本；现通道激活（游戏内文本框聚焦，判定用 native 真实状态）时把打印键字符补经 SDL 文本通道提交、与按键事件成对下发，对齐桌面端 keydown 与字符事件成对到达的语义；通道关闭时只转发按键，不影响游戏按键绑定
5. **旧格式（64x32）皮肤切换页面后渲染错乱 (#1928)**：surface 重建后重上传的纹理未做尺寸归一化，位图以原始 64x32 尺寸上传却被 64x64 UV 采样，切页触发重上传后整体错位；修复为归一化后回写 texture
6. **布局编辑页内开关"请求最高刷新率"崩溃 (#1927)**：开关回调直接把宿主强转 JVMActivity，非游戏宿主（布局编辑页）内切换即 ClassCastException；改为 instanceof 判定，仅宿主为 JVMActivity 时应用最高刷新率策略
7. **Modrinth 无图标项目进收藏页崩溃**：无图标项目 icon_url 为 null，流入 Kotlin 非空字段即崩；两处 toMod() 源头兜底空串
8. **聚合搜索分类标签泄漏内部键名**：Modrinth 条目的分类/加载器 slug（如 babric）缺少对应本地化串时，getLocalizedText 未命中回退键名本身，列表直接显示 `modrinth_category_babric`；对照 Modrinth API 补齐 13 个缺失串（babric/bta_babric/canvas/geyser/iris/java_agent/legacy_fabric/liteloader/minecraft/nilloader/optifine/ornithe/vanilla），getLocalizedCategory 未命中时回退原始 slug 防止未来再泄漏
9. **收藏页一键下载不可取消且可重复触发**：解析改为可取消协程，loading 未复位时再次点击提示等待
10. **自定义渲染器插件 SDL GL 库路径错误**：v1 插件约定 glName/eglName 以 `/` 开头表示相对插件 nativeLibraryDir，SDL GL 分支却当作绝对路径透传，产出 `/libX.so` 坏路径，此前仅靠 SDL dlopen 失败后按 soname 走 LD_LIBRARY_PATH 回落才能工作；现按约定拼接插件目录，并镜像 EGL 分支增加存在性检查——路径不存在时不设置该环境变量，交给 SDL 按自身默认解析

### English

#### ✨ New Features

1. **Pinned favorites in the version list**: Version entries gain a star favorite button (auto_tint follows the theme); pinned entries are placed first in favorite order and the rest sort by real version descending. Pins persist per Profile (VersionPinManager, merged into the AppSettings store). Pinned entries support long-press drag reordering within the pinned range only; on release the order merges back into the full pinned list for persistence, and the main screen's long-press version-card quick-switch popup shows the same order. The list also switched to DiffUtil partial refresh: star/check state rebinds locally via payloads, so favoriting and selection no longer replay the whole list's animation; the viewport is anchored around diff dispatch so favoriting/unfavoriting never scrolls, and scroll-to-selected happens only on dataset changes. Also fixes an out-of-bounds crash from DiffCallback sharing a mutable list reference across cold-load snapshot → recomputed emissions
2. **Layout copy**: The layout manager gained a copy feature that pops up a dialog to edit the info and generates a random new id. Key data of lightweight objects is completed before cloning, and ControlViewGroup/ViewData clones are now deep copies that carry the dataLoaded flag, fixing copies rendering nothing in the editor due to failed lazy loading

#### ⚡ Improvements

1. **Automatic mod list refresh (#1896)**: The mod manager page reloads automatically after downloads land on disk or mods are updated (ModsChanged event stream with 300ms debounce); changes during a scan are reconciled with a supplementary scan in the completion callback, and re-entering ModListPage no longer rescans unconditionally (compared against the most recent scan). The same rework moves the version list, download manifests, and search onto ViewModel state machines: snapshots emit first for instant rendering with full recomputation in the background; download manifests cache across pages by libraryId so re-entering no longer re-fetches, and failures keep the previous list with a retry entry; the mod detail page pins its owning mode via pinnedPageId, fixing mods being downloaded into the shader-pack directory; temp pages remove their view on dismiss immediately, leaving no mistappable fade-out period

#### 🐛 Bug Fixes

1. **UI freezing when launching modded instances on 26.3+**: NeoForge 12 removed the `-Dfml.earlyprogresswindow` property channel (FMLConfig only reads config/fml.toml), so the old flag stopped working; the early-loading window's ANGLE/Vulkan render thread allocates gralloc buffers repeatedly during the startup scan and deadlocks with the launcher UI's present on the vendor gralloc process's shared lock, starving RenderThread and freezing the whole UI until ANR. generateOptionsTxt now unconditionally merges `earlyWindowControl = false` into fml.toml line-wise (the key goes at the file head to avoid falling into table scope, with other user config preserved)
2. **Black bars and misaligned clicks after runtime window resize under SDL rendering**: The SDL window consumes no GLFW window events, so changing the resolution in-game left the view size unchanged, SizeChanged never fired, and viewport and buffer sizes diverged; everything now converges on SdlBridge.syncResolution, with render window size computation unified and the render state of the surface-reuse branch restored
3. **Forced-resolution letterbox misplacement**: Now driven by layout callbacks and computed from the parent container's measured size instead of a possibly stale static layout snapshot
4. **External keyboards unable to type text in-game under SDL mode**: The SDL render path (MC 26.3+) registers no GLFW char callback, so the only text channel is SDL's text-input channel — which receives IME commits only, and physical keyboard presses never synthesized text. While the channel is active (an in-game text field is focused, judged from the native true state), printable key characters are additionally committed through the SDL text channel paired with the key event, matching desktop semantics where keydown and char events arrive together; with the channel closed only key events are forwarded, leaving game key bindings untouched
5. **Old-format (64x32) skins rendering incorrectly after switching pages (#1928)**: Textures re-uploaded after surface recreation were not size-normalized — the bitmap uploaded at its native 64x32 was sampled by 64x64 UVs, misplacing everything once a page switch triggered a re-upload; the fix normalizes before writing back to the texture
6. **"Request highest refresh rate" toggle crashing inside the layout editor (#1927)**: The toggle callback cast its host straight to JVMActivity, throwing ClassCastException in non-game hosts (the layout editor); it now instanceof-checks and only applies the max-refresh-rate policy when the host is a JVMActivity
7. **Icon-less Modrinth entries crashing the favorites page**: icon_url is null for entries without icons and flowed into a Kotlin non-null field; both toMod() sites now fall back to an empty string
8. **Aggregation-search category tags leaking internal key names**: When a Modrinth entry's category/loader slug (e.g. babric) lacks a localized string, getLocalizedText fell back to the key itself and the list displayed `modrinth_category_babric`; 13 missing strings were added against the Modrinth API (babric/bta_babric/canvas/geyser/iris/java_agent/legacy_fabric/liteloader/minecraft/nilloader/optifine/ornithe/vanilla), and getLocalizedCategory falls back to the raw slug to prevent future leaks
9. **Favorites-page one-click download neither cancellable nor re-trigger-safe**: Parsing now runs in a cancellable coroutine, and clicking again while loading has not been reset shows a wait hint
10. **Wrong SDL GL library path for custom renderer plugins**: The v1 plugin convention is that a leading `/` in glName/eglName means relative to the plugin's nativeLibraryDir, but the SDL GL branch passed it through as absolute, producing broken paths like `/libX.so` that only worked thanks to SDL's soname fallback over LD_LIBRARY_PATH after dlopen failure. The path is now joined against the plugin directory, and mirroring the EGL branch an existence check was added: when the path does not exist the environment variable is left unset, letting SDL resolve by its own defaults

## [1.3.3.9] - 2026-10-10

### 中文

#### ✨ 新功能

1. **「同时控制视角」开关 (#1922)**：右菜单手势分类新增开关，默认关闭。触控板拖动与按键的指针跟随是两条独立的转视角路径，此前会同时下发增量、互相干扰；关闭时由 FCLInput 记录视角占用者，先开始拖动的一方独占，另一方的增量在占用期间被直接丢弃（锚点照常推进，不把这段位移累积到释放后一次性下发），抬起即释放——按键侧在抬起/取消与 cancelAllEvent 两处释放，触控板侧在 UP/CANCEL 释放；切换开关时清空占用者，避免上一模式遗留的占用阻塞另一来源；开关持久化到游戏菜单设置，旧配置缺失时默认关闭

#### 🐛 修复

1. **26.3 下打开文件夹/链接失效 (#1921)**：26.3 的游戏改用 SDL_OpenURL（Blaze3D.openUri）打开链接与文件夹，而 SDLActivity.openURL 原实现自建 ACTION_VIEW Intent 并带 NO_HISTORY/MULTIPLE_TASK/NEW_DOCUMENT 标志，file: 路径因缺少权限与对应 Activity 而打不开；改为转交 FCLBridge.openLink，与启动器内其它打开入口共用同一套分发——file: 路径由启动器弹文件浏览器，其余交给系统
2. **「按住」交互被瞬间打断 (#1923)**：机械动力等模组的数值设置界面需要按住右键拖动、松开右键才确认，而打开该界面本身会切换光标模式，GameMenu 在模式切换时无条件补发仍被视为按下的鼠标键释放，右键在界面刚打开的一瞬间就被松掉；模式切换并不等于事件来源丢失——手指或鼠标键仍按住时 UP 会照常到达，抢先补发反而制造了假释放；新增 FCLInput.onCursorModeChanged 仅作废悬停坐标快照（避免切换点的坐标跳变派生出整段位移），不再补发释放；切后台、窗口失焦这些真正丢失来源的场景仍走 resetExternalMouseState
3. **按住期间切换光标模式导致长按手势合成的鼠标键卡住**：触控板长按超过阈值后会按下按滑动方向合成的左/右键，原实现只在捕获模式分支的 UP/CANCEL 里释放；按住期间切换光标模式会让抬手事件落到另一模式的分支，合成的按键便一直留在按下状态；改为在分流之前统一撤销未触发的长按并释放合成的鼠标键

### English

#### ✨ New Features

1. **"Simultaneous View Control" toggle (#1922)**: A new toggle in the right menu's gesture section, off by default. Touch-pad dragging and key-based pointer follow are two independent look paths that used to send deltas at the same time and interfere with each other; with the toggle off, FCLInput tracks a look owner, the side that starts dragging first owns control and the other side's deltas are dropped while it is held (the anchor still advances, so the displacement is not accumulated and flushed on release), and it is released on lift — the key side releases in both the up/cancel path and cancelAllEvent, the touch-pad side on UP/CANCEL. Toggling the switch clears the owner so a leftover from the previous mode cannot block the other source, and the setting persists in the in-game menu settings, defaulting to off when absent from an older config

#### 🐛 Bug Fixes

1. **Opening folders/links doing nothing on 26.3 (#1921)**: On 26.3 the game opens links and folders through SDL_OpenURL (Blaze3D.openUri), while SDLActivity.openURL built its own ACTION_VIEW intent with NO_HISTORY/MULTIPLE_TASK/NEW_DOCUMENT flags, so file: paths failed for lack of permission and a matching activity; it now forwards to FCLBridge.openLink, sharing one dispatch path with the launcher's other open entries — the launcher shows the file browser for file: paths and delegates the rest to the system
2. **"Hold" interactions cut short (#1923)**: Numeric settings screens in mods such as Create require holding the right button while dragging and confirm when it is released, yet opening such a screen itself switches the cursor mode, and GameMenu unconditionally resent releases for buttons still considered held — dropping the right button the moment the screen opened; a mode switch is not a lost event source (the up event still arrives while a finger or mouse button is held), so pre-emptively resending created a false release; FCLInput.onCursorModeChanged now only invalidates the hover-coordinate snapshot (so the coordinate jump at the switch point cannot derive a whole segment of displacement) without resending releases, while genuinely-lost-source cases (backgrounding, window focus loss) still go through resetExternalMouseState
3. **Mouse buttons synthesized by the long-press gesture getting stuck when the cursor mode changed mid-hold**: After the touch pad's long press exceeds its threshold it holds a left/right button synthesized from the slide direction, and the old code released it only in the capture branch's UP/CANCEL; switching cursor mode mid-hold routed the up event to the other branch, leaving the synthesized button down forever; the untriggered long press is now cancelled and the synthesized buttons released before the branch split

## [1.3.3.8] - 2026-10-10

### 中文

#### ✨ 新功能

1. **陀螺仪重构与触控加速 (#1876)**：陀螺仪由绝对坐标补发改相对增量流，仅在游戏捕获指针（转视角）时生效，退出捕获态不再补发绝对坐标，消除关闭陀螺仪时视角被拽回；角速度经滑动窗口平均抑制手抖、低于死区的微小移动视为噪声忽略，轴映射随屏幕旋转自适应；灵敏度与反转拆分为横向/纵向独立设置；触摸板新增「滑动加速」与「距离加速」开关，分别按滑动速度与本次按住的累计距离放大转视角增量；触摸坐标与光标/指针位置全程 float 透传，取整交给 native 侧，消除慢速移动时小步长增量被截断导致的转视角顿挫
2. **外置键鼠链路健壮性重构 (#1878)**：指针捕获增加看门狗，静默丢失自动重试，持续失败降级为悬停差值转视角，未捕获鼠标的 touch 点击补投按键；实体鼠标模式仅游戏内维持捕获、菜单态用系统指针，切换即时生效；鼠标键状态机去重，根治右键/中键经系统转换与原始事件双触发的问题；右菜单鼠标页新增指针捕获切换键与输入法切换键设置，支持主键+修饰键组合（默认 F8 与 Shift+Enter），冲突组合拒绝绑定；快捷键匹配后按下与抬起一律不再下发（此前只吞抬起会让游戏侧持续按住），按键监听态在菜单收起、菜单视图隐藏与页面暂停三处统一放弃
3. **游戏会话前台服务保活**：游戏界面创建时启动 specialUse 类型前台服务（通知可点击返回游戏会话），销毁时停止；游戏运行期间进程不再是缓存级优先级，降低切后台后因内存占用被系统回收的概率
4. **强制分辨率迁入游戏内菜单**：由版本设置迁移至右菜单调试分类，默认 1920×1080，开关即时生效，宽高可经设置按钮实时修改；启动参数宽度补上 cursorOffset，与 surface 回调、刷新尺寸三处口径一致；屏幕→游戏坐标换算收敛进 FCLBridge，新增 pushEventLookDelta 统一四处视角增量发送点，强制分辨率下统一除拉伸系数，修复光标偏移与视角增量偏差；移除版本设置与 SharedPreferences 旧入口
5. **接入 Android 12+ 系统游戏模式**：manifest 声明 android.game_mode_config，并在 res/xml-v33 声明拒绝系统降分辨率与帧率覆写干预（API 33 属性），性能/省电策略可对应用单独配置
6. **文件浏览器常规文件管理 (#1875)**：新建文件夹/文件、重命名、删除（二次确认）、复制/剪切/粘贴（会话级剪贴板，重名自动追加序号）；排序方式（名称/大小/修改时间）与显示隐藏文件开关经 SharedPreferences 持久化；长按条目弹出详情/重命名/删除/复制/剪切/分享菜单；浏览模式与多选模式支持全选、批量复制/剪切/删除；文件操作走 IO 线程，目录大小后台计算，失败提示并记录日志；单选文件选择模式不提供批量入口（批量结果会违反单选契约）
7. **Vulkan 兼容性检测禁用开关 (#1911)**：版本设置页渲染分组新增开关并持久化到版本设置，开启后启动 26.2+ 版本跳过 Vulkan 兼容性检测及相关提示
8. **glfwGetWindowPos 补全 (#1915)**：补上 IntBuffer 重载并对齐官方签名，数组版由固定返回 0 改为返回真实窗口坐标

#### ⚡ 优化

1. **Xms 与 Xmx 解耦**：Xms 取 min(512MB, Xmx)，堆按需增长；Xms=Xmx 会让 G1 按峰值全量提交物理内存且不收缩堆，白占内存易触发系统杀进程与温控
2. **陀螺仪旋转缓存化**：屏幕旋转改由 DisplayListener 推送刷新缓存，不再在每个传感器事件里查询显示服务；时间系数更名 TIME_SCALE 并补充标定注释

#### 🐛 修复

1. **26.3 下快捷输入与「发送文本」无效 (#1909)**：SDL 渲染路径不注册 GLFW 字符回调，字符改经 SDL 文本输入通道提交，新增 GameTextSender 收敛文本提交入口（快捷输入与按钮发送文本共用）；聊天栏打开后轮询等待 native 文本输入通道激活再提交，超时丢弃并记日志
2. **按住拖动视角时开关游戏界面视角突跳**：按住期间进出捕获态/菜单态会切换锚点含义，跨模式继续拖动时整段位移被一次性下发；TouchPad 增加光标模式快照，MOVE 检测到模式变化即从当前光标重新锚定并丢弃本帧
3. **部分设备 60fps 锁定**：窗口级 preferredDisplayModeId 硬请求同分辨率下最高刷新率档（只比同分辨率，避免选中低分辨率高刷档）；surface 投票目标改由 supportedModes 计算（不再硬编码 120），兼容标志改 CHANGE_FRAME_RATE_ALWAYS，非无缝切档机型也生效；DisplayListener 监听系统中途降档（智能刷新率/省电）自动重发请求，1s 冷却防 ROM 回调风暴；右菜单调试分类新增「请求最高刷新率」开关（默认开），关闭即清除两类请求回落系统自适应
4. **按键与字符成对补发误伤非 Cleanroom 实例**：成对补发本是 Cleanroom 的 lwjglx 兼容层所需，此前对所有实例生效；改为仅 Cleanroom 生效，标志随启动参数落在 FCLBridge 上（launch 线程无 Looper，不能在启动线程触碰 CallbackBridge）
5. **模组列表搜索/筛选后远程信息查询丢失 (#1912)**：连续搜索时每轮刷新会取消在途查询，而条目 view 可能被原位复用（既不重绑定也不触发 attach），最后一轮刷新后查询不再发起；列表变化后 post 到布局完成主动扫描可见条目补发查询；同时修复 view 复用时上一个条目的在途查询把远程信息写错条目
6. **冷启动点击模组收藏无法进入详情 (#1910)**：DownloadPage 新建实例的 pageId 默认值恰为模组模式，但 switchType 从未执行时仓库与回调均为 null，原守卫仅比较 pageId 会跳过初始化，构造详情页的空指针被 Task 框架吞掉表现为静默无跳转；改用 typeInitialized 标志与 isTypeReady 判断
7. **账户/版本页标题动画重复触发**：标题动画原由点击回调与 pageSelectedListener 两处触发，连点会连续播放多次；收拢到 pageSelectedListener 单点调用
8. **手柄输入模式对话框小屏无法关闭 (#1894)**：内容改为 ScrollView 包裹、确认按钮固定底部，小屏横屏不再被裁掉；支持手柄操作对话框（上下选择模式，A/Start 确认）
9. **整合包导出页**：作者改用账户游戏名、文件名自动预填；描述框由固定 200dp 改为自适应高度（minHeight 100dp）；单行输入改完成动作，并区分误清焦点与正常失焦，修复从文件选择器返回后键盘自动弹出

### English

#### ✨ New Features

1. **Gyroscope rework & touch acceleration (#1876)**: The gyroscope switched from absolute-coordinate resend to a relative delta stream — it only acts while the game has captured the pointer (look mode), and no absolute coordinates are resent on exit, so the view is no longer dragged back; angular velocity passes through a moving-average window to suppress hand tremor and sub-dead-zone movements are treated as noise, with the axis mapping following screen rotation; sensitivity and inversion are now separate for the horizontal/vertical axes; the touch pad gained "slide acceleration" and "distance acceleration" toggles that scale the look delta by slide speed and by the accumulated distance of the current hold; touch coordinates and cursor/pointer positions are now floats end-to-end (rounding is left to the native side), removing the stutter caused by truncated increments during slow movements
2. **External mouse/keyboard robustness rework (#1878)**: Pointer capture gained a watchdog that retries silent loss and degrades to hover-delta look when capture keeps failing, re-sending touch clicks as button presses while uncaptured; physical-mouse mode keeps capture only in-game and hands the system pointer back in menus, switching immediately; a mouse-button state machine deduplicates right/middle button events that used to fire twice (system-translated and raw); the mouse page of the right menu gained customizable shortcut keys for the pointer-capture toggle and the IME toggle with modifier-key combinations (defaults F8 and Shift+Enter), rejecting conflicting combinations; matched shortcuts now swallow both key-down and key-up (previously only key-up was swallowed, leaving the game stuck pressing), and the key-listening state is abandoned in all three cases — menu collapsed, menu view hidden, page paused
3. **Game session foreground service**: A specialUse foreground service (its notification taps back into the game session) starts with the game activity and stops with it, so the process is no longer at cached priority while Minecraft runs and is less likely to be killed in the background for memory pressure
4. **Forced resolution moved into the in-game menu**: Relocated from version settings to the debug section of the right menu, defaulting to 1920×1080, applied immediately with width/height editable live; the launch-parameter width now includes cursorOffset, matching the surface callback and the resize path; screen-to-game coordinate conversion is consolidated into FCLBridge with a new pushEventLookDelta unifying all four look-delta send sites and dividing by the stretch factor under forced resolution, fixing cursor offset and look-delta drift; the old version-setting and SharedPreferences entries were removed
5. **Android 12+ system game mode**: The manifest declares android.game_mode_config and res/xml-v33 declares the refusal of system downscaling and frame-rate overrides (API 33 attributes), so performance/battery policies can be configured per app
6. **File browser file management (#1875)**: Create folder/file, rename, delete (with confirmation), copy/cut/paste (session clipboard, duplicate names get a numeric suffix); sort order (name/size/mtime) and a show-hidden-files toggle persisted via SharedPreferences; long-press menu with details/rename/delete/copy/cut/share; browse and multi-select modes support select-all and batch copy/cut/delete; file operations run on IO threads with directory sizes computed in the background, and failures are reported and logged; single-selection mode hides batch entries (batch results would violate the single-selection contract)
7. **Vulkan check disable switch (#1911)**: A new toggle in the Render group of version settings, persisted per version, skips the Vulkan compatibility check and its prompts when launching 26.2+ versions
8. **glfwGetWindowPos completed (#1915)**: Added the IntBuffer overload aligned with the official signature, and the array version now returns real window coordinates instead of always 0

#### ⚡ Improvements

1. **Xms decoupled from Xmx**: Xms is now min(512MB, Xmx) so the heap grows on demand — Xms=Xmx made G1 commit all physical memory up front at peak size and never shrink it, wasting memory and inviting system kills and thermal throttling
2. **Gyroscope rotation caching**: Screen rotation is refreshed through a DisplayListener instead of querying the display service on every sensor event; the time coefficient was renamed TIME_SCALE with calibration notes added

#### 🐛 Bug Fixes

1. **Quick input and the "send text" button not working on 26.3 (#1909)**: The SDL render path does not register GLFW character callbacks, so text is now committed through the SDL text-input channel via a new GameTextSender entry shared by both paths; after the chat bar opens it polls until the native text-input channel is active and drops the text with a log if it times out
2. **View jump when holding to look while opening/closing in-game screens**: Switching between capture and menu modes mid-hold changes the meaning of the anchor, so the whole displacement was sent at once; TouchPad now snapshots the cursor mode and re-anchors from the current cursor on a mode change during MOVE, discarding that frame
3. **60fps lock on some devices**: The window now hard-requests the highest refresh-rate mode at the same resolution (comparing only same-resolution modes, so a lower-resolution high-refresh mode is never picked) and the surface vote target is derived from supportedModes instead of a hard-coded 120, with CHANGE_FRAME_RATE_ALWAYS so non-seamless devices benefit too; a DisplayListener re-requests the mode when the system drops it midway (adaptive refresh/battery saver) with a 1s cooldown, and a "request max refresh rate" toggle (default on) was added to the debug section of the right menu — turning it off clears both requests and returns to system-adaptive refresh
4. **Paired key/char resend affecting non-Cleanroom instances**: The paired resend is required by Cleanroom's lwjglx compatibility layer but used to apply to every instance; it is now Cleanroom-only, with the flag set on FCLBridge by the launch parameters (the launch thread has no Looper, so CallbackBridge must not be touched there)
5. **Remote mod info lost after mod-list search/filter refresh (#1912)**: Each refresh of a running search cancels in-flight queries, and item views may be reused in place (no rebind, no attach), so the final refresh issued no queries; the list now posts a scan of visible items after layout to re-issue pending queries, and a reused view cancels the previous item's in-flight query so remote info no longer lands on the wrong item
6. **Mod favorites silently failing to open details on cold start (#1910)**: A newly created DownloadPage defaults its pageId to the MOD mode while switchType had never run, leaving repository and callbacks null; the old guard only compared pageId and skipped initialization, and the resulting NPE was swallowed by the Task framework; replaced with a typeInitialized flag and an isTypeReady check
7. **Account/version page title animation firing repeatedly**: The animation was triggered both from click callbacks and the pageSelectedListener, so rapid taps played it several times; it is now triggered only from the pageSelectedListener
8. **Gamepad input-mode dialog undismissable on short screens (#1894)**: The content is now wrapped in a ScrollView with the confirm button pinned below it, so short landscape screens no longer clip it; the gamepad can operate the dialog (up/down to select a mode, A/Start to confirm)
9. **Modpack export page**: The author now uses the account's game name and the file name is pre-filled; the description box changed from a fixed 200dp to wrap_content (minHeight 100dp); single-line inputs use a done action, and focus restore now distinguishes accidental clearing from normal focus loss, fixing the keyboard popping up after returning from the file picker

## [1.3.3.7] - 2026-10-05

### 中文

#### ✨ 新功能

1. **Vulkan 设备检测与驱动能力补齐 (#1866)**：新增 native 检测模块，dlopen 系统 libvulkan 或经 liblinkerhook 加载 Turnip 驱动，枚举物理设备读取 apiVersion/扩展/特性，并移植 MC 版本与 Vulkan 依赖关系表；启动 26.2+ 版本前自动校验（缓存命中直接判定，无缓存时询问检测），不满足时列出缺失项警告，确认后仍可继续启动；版本设置页新增「检测 Vulkan」入口与结果对话框，展示总体结论、版本区间支持情况与逐项扩展/特性依赖标注；检测结果经 DataStore 缓存，驱动状态或检测规则变更时自动失效；vkshim 包装系统 Vulkan 加载器，设备缺失 VK_EXT_vertex_attribute_divisor 时用 KHR/核心功能合成，并补齐 fillModeNonSolid（线框/点填充）降级模拟；同时修复 Turnip 驱动下检测失败的问题
2. **版本深度删除 (#1873)**：版本列表删除弹窗新增深度删除，可一并清理仅被该版本引用的库与资源文件（libraries、资产索引与对象、虚拟资产目录）；删除前对规范路径做目录内断言，携带 `..` 或指向共享目录之外的路径一律跳过并记日志；删除与深度删除过程实时显示进度日志，完成后的统计与失败原因改由对话框展示，不再一闪而过的 Toast
3. **模组列表排序 (#1892)**：支持名称/文件名/大小/修改时间四个维度，重复选择同一维度切换升降序；排序选择经 DataStore 全局持久化，重启后保持；排序模式下扫描完成后在后台排序再一次性显示，大小/修改时间排序先批量读取文件属性再比较，避免比较器内反复 IO
4. **数值调节条加减按钮**：FCLNumberSeekBar 左右新增主题色圆底加减按钮，点按步进一个显示单位、长按连发、滑出热区取消，触控热区以轨道端点为界，与数值文本点按/拖动互不干扰
5. **皮肤对话框预览同步开关状态 (#1884)**：离线/微软账户皮肤对话框的 3D 预览应用「3D 皮肤层」与「身体腿部分离」开关状态，与主界面显示效果保持一致

#### ⚡ 优化

1. **模组扫描缓存与增量刷新**：ModManager 按版本缓存共享实例并增加目录快照校验，同一版本避免重复全量扫描；模组下载完成后事件通知管理页增量刷新，无需重新进入页面
2. **已安装标记跨源匹配**：模组下载页「已安装」标记支持跨源匹配，聚合反查同时命中 Modrinth 与 CurseForge，任一来源已安装即正确标注

#### 🐛 修复

1. **Forge/NeoForge/OptiFine 安装卡死且无法取消 (#1903)**：安装器进程运行器协程化，轮询间隔检查任务取消，取消即杀 :jvm 进程并中止任务，修复安装卡在处理器阶段时取消按钮无效；退出码/启动标记文件名带会话 ID，取消后立即重试不再读到陈旧退出码；超时判定引入 CPU 进度检测（/proc utime+stime），无进展 3 分钟判挂起，procfs 不可用时退化为日志空闲 10 分钟，单次尝试绝对时限 15 分钟；处理器消息显示步骤 i/N、jar 名、JRE 版本与已运行时长，静默处理器阶段任务消息持续走动，不再表现为假死
2. **控制器初始化竞态**：修复控制器初始化竞态导致的保存报错与用户布局丢失
3. **oshi 系统信息初始化崩溃**：oshi 5.x 的 initProcessorCounts 返回 List，误包装成 Pair 导致构造遍历时抛 IncompatibleClassChangeError
4. **Quilt 安装崩溃**：Quilt meta JSON 缺少 intermediary 字段时判空跳过，不再空指针崩溃
5. **SDL 消息框**：修复 message 误设为标题导致错误信息显示不全

### English

#### ✨ New Features

1. **Vulkan device detection & driver capability shimming (#1866)**: A new native detection module dlopens the system libvulkan or loads the Turnip driver via liblinkerhook, enumerates physical devices for apiVersion/extensions/features, with a ported MC-version-to-Vulkan dependency table; Vulkan support is now verified automatically before launching 26.2+ versions (cached results are judged directly, otherwise detection is offered), and when requirements are unmet a warning lists the missing items while still allowing launch; version settings gained a "Detect Vulkan" entry with a result dialog showing the overall verdict, per-version-range support and per-item extension/feature annotations; results are cached in DataStore and invalidated automatically when the driver or rules change; vkshim wraps the system Vulkan loader, synthesizing VK_EXT_vertex_attribute_divisor from KHR/core equivalents when missing, plus a fillModeNonSolid (wire/point fill) fallback simulation; the detection failure under Turnip drivers is also fixed
2. **Version deep deletion (#1873)**: The version list delete dialog gained deep deletion, which also cleans up libraries and assets referenced only by that version (libraries, asset indexes/objects, virtual assets); every path is asserted to stay inside its shared directory after canonicalization — paths carrying `..` or pointing outside are skipped and logged; deletion and deep deletion now show real-time progress logs, with final stats and failure reasons presented in a dialog instead of fleeting toasts
3. **Mod list sorting (#1892)**: Four dimensions — name/filename/size/modification time — with ascending/descending toggled by re-selecting the same dimension; the choice is persisted globally via DataStore; in sorting mode the list is sorted in the background after scanning and shown in one pass, and size/mtime sorting batch-reads file attributes before comparing to avoid repeated IO inside comparators
4. **Seek bar stepper buttons**: FCLNumberSeekBar gained themed round +/- buttons on both sides — tap steps one display unit, long-press repeats, sliding out cancels; the touch targets are bounded by the track endpoints and never overlap the value text tap/drag area
5. **Skin dialog preview honors switches (#1884)**: The 3D preview in the offline/Microsoft account skin dialogs now applies the "3D skin layer" and "body-leg separation" switch states, matching the main interface

#### ⚡ Improvements

1. **Mod scan caching & incremental refresh**: ModManager caches a shared instance per version with a directory-snapshot check, avoiding repeated full scans of the same version; after a mod download completes, an event notifies the manage page to refresh incrementally
2. **Cross-source "installed" badge**: The "installed" badge on the mod download page now matches across sources — the aggregate reverse lookup hits both Modrinth and CurseForge, so an install from either source is labeled correctly

#### 🐛 Bug Fixes

1. **Forge/NeoForge/OptiFine installation freezing and being impossible to cancel (#1903)**: The installer process runner is now coroutine-based — each poll checks the task's cancellation supplier, killing the :jvm process and aborting the task on cancel, fixing the dead cancel button while stuck in a processor stage; exit-code/start marker files carry a session ID so an immediate retry never reads stale exit codes; the hang detection now uses CPU-time progress (/proc utime+stime) — 3 minutes without progress is judged hung, degrading to 10-minute log-idle when procfs is unavailable, with a 15-minute absolute cap per attempt; processor messages show step i/N, jar name, JRE version and elapsed time, so silent processor stages no longer look frozen
2. **Controller initialization race**: Fixed save errors and user layout loss caused by a controller initialization race
3. **oshi system-info initialization crash**: oshi 5.x's initProcessorCounts returns a List which was wrongly wrapped as a Pair, throwing IncompatibleClassChangeError during construction iteration
4. **Quilt installation crash**: Missing intermediary field in Quilt meta JSON is now skipped gracefully instead of throwing a NullPointerException
5. **SDL message boxes**: Fixed incomplete error messages caused by the message text being set as the title

## [1.3.3.6] - 2026-09-30

### 中文

#### ✨ 新功能

1. **整合包导出**：新增 Modrinth（.mrpack）与 CurseForge 整合包导出，复用导出向导界面，支持覆盖文件筛选、禁用/旧版模组自动跳过、可选打包配置与模组覆盖文件；CurseForge 导出经批量指纹反查服务端文件 ID (#1859)
2. **全新引导组件**：自研引导遮罩替换停更的 TapTargetView，覆盖账户、启动与各菜单入口，遮罩带位置过渡动画；引导文案同步补充长按版本卡片快速切换、联机等说明
3. **Fabric/Quilt 安装自动选择 API**：安装新游戏选择 Fabric/Quilt 加载器时自动勾选对应的 Fabric API / QSL
4. **"更新内容"入口**：启动器设置新增入口，可重复查看当前版本的更新说明 (#1856)；检查更新与更新内容拉取改同步 CAS 防抖，修复快速连点重复触发
5. **控件编辑器吸附开关**：编辑吸附新增"仅吸附相邻按键"选项 (#646)

#### ⚡ 优化

1. **启动卡顿优化**：启动准备段（版本解析、模组全量扫描等重活）迁至后台线程，消除点击启动时的界面卡顿，准备弹窗内实时显示解析与扫描模组进度
2. **皮肤模型判定**：优先使用账户提供的模型类型，无指定时再回退图像检测
3. **lwjgl3ify**：兼容补丁改为启动时内存合并，不再改写版本 JSON 文件
4. 内部清理：删除 fakefx 包 113 个不可达死代码类，删除未使用的帮助文档组件与孤儿布局

#### 🐛 修复

1. **控件编辑器系列**：新建/克隆控件默认屏幕中心并对齐组 z 序，修复添加控件被菜单遮挡看似消失 (#1865)；配置文件原子写入与布局按键数据按 id 去重，避免崩溃后键位重复 (#624)；仅吸附相邻按键时同边对齐只对另一轴相邻目标开放，修复无法与同一按钮横纵两轴同时对齐
2. **整合包更新**：修复 Modrinth 整合包更新读取旧配置时 TypeToken 误用 Curse 清单类型，导致 ClassCastException 必然回滚
3. **账户与收藏**：补全 Classic 账户密码重登弹窗，修复重登线程永久阻塞；收藏库补 v1→v2 正式迁移替代破坏式重建，修复收藏数据损坏
4. **渲染**：EGL 上下文重建后未重传披风纹理，导致切换页面后披风消失；初始默认皮肤 alex 与渲染模型不一致导致手臂透明
5. **日志分享**：迁移后台线程并对超大文件跳过处理，避免 ANR (#1871)
6. **主题透明度**：主题色透明度不再影响文字与图标可见性
7. **其他**：Java 管理弹窗删除图标过小且删除选中项后未回落自动选择；亮色模式下引导气泡文字看不清；GameOption 键值表与文件观察者改实例级，防止跨游戏目录串数据；OAuth 取消标志跨线程可见性与缓存 Storage 并发竞态等

### English

#### ✨ New Features

1. **Modpack export**: Added Modrinth (.mrpack) and CurseForge modpack export, reusing the export wizard — with override-file filtering, automatic skipping of disabled/old mods, optional config and override packaging; CurseForge export resolves server-side file IDs via batch fingerprint lookup (#1859)
2. **New onboarding component**: An in-house spotlight overlay replaces the unmaintained TapTargetView, covering the account, launch and menu entries, with position transition animations; the guide copy now also covers long-pressing the version card for quick switching, multiplayer and more
3. **Auto-select API when installing Fabric/Quilt**: Installing a new game with the Fabric/Quilt loader now auto-selects the matching Fabric API / QSL
4. **"What's New" entry**: Launcher settings gained an entry to review the current version's update notes at any time (#1856); the update check and notes fetch now use a synchronous CAS debounce, fixing duplicate triggers from rapid tapping
5. **Control editor snap toggle**: Editor snapping gained a "snap to adjacent buttons only" option (#646)

#### ⚡ Improvements

1. **Launch stutter fix**: The launch preparation stage (version parsing, full mod scanning and other heavy work) moved to a background thread, eliminating UI stutter when tapping launch; the preparation dialog shows parsing and scanning progress in real time
2. **Skin model detection**: The account-provided model type is preferred, falling back to image detection only when unspecified
3. **lwjgl3ify**: Compatibility patches are now merged in memory at launch instead of rewriting the version JSON file
4. Internal cleanup: removed 113 unreachable dead-code classes from the fakefx package, plus unused help-document components and orphan layouts

#### 🐛 Bug Fixes

1. **Control editor series**: New/cloned controls now default to the screen center with aligned z-order, fixing added controls seemingly disappearing behind menus (#1865); config files are written atomically and layout key data is de-duplicated by id, preventing duplicated keys after crashes (#624); when "snap to adjacent buttons only" is on, same-edge alignment is only offered to adjacent targets on the other axis, fixing the inability to align with the same button on both axes
2. **Modpack updates**: Fixed Modrinth modpack updates always rolling back due to a TypeToken misusing the Curse manifest type when reading old configs, causing a ClassCastException
3. **Accounts & favorites**: Completed the Classic account password re-login dialog, fixing a permanently blocked re-login thread; the favorites database gained a proper v1→v2 migration replacing the destructive rebuild, fixing corrupted favorites data
4. **Rendering**: Fixed the cape disappearing after page switches because the EGL context recreation did not re-upload the cape texture; fixed transparent arms caused by the initial default alex skin mismatching the render model
5. **Log sharing**: Moved to a background thread and skips processing oversized files, preventing ANR (#1871)
6. **Theme transparency**: Theme color transparency no longer affects text and icon visibility
7. **Others**: The Java management dialog's delete icon was too small and the selection did not fall back after deleting; onboarding bubble text was hard to read in light mode; GameOption key tables and file watchers are now instance-level, preventing data leaking across game directories; OAuth cancel-flag cross-thread visibility, cache Storage concurrency races, and more

## [1.3.3.5] - 2026-09-25

### 中文

#### ✨ 新功能

1. **兼容 lwjgl3ify，开箱即玩 GT New Horizons**：自动检测 mods 目录中的 lwjgl3ify 并合并内嵌 relauncher 配置（RetroFuturaBootstrap 主类、Java 版本要求、全套 --add-opens 参数与依赖闭包），合并幂等、lwjgl3ify 升级后自动重新合并，首次合并前自动备份原版本 JSON；内嵌库按来源重写 Maven 下载地址，forgePatches 构件从 jar 内离线还原；自动关闭桌面快捷方式生成，避免在 Android 上静默退出；版本设置强制 jre8 时提示切换 Auto 并建议 ≥4GB 内存
2. **Legacy Fabric 加载器安装**：同步上游 HMCL，安装页新增 Legacy Fabric / Legacy Fabric API 条目，与 Fabric 按是否存在 net.legacyfabric 库互斥区分，兼容矩阵、依赖绑定与版本区间对齐上游；启动链路将 legacyfabric 归入 fabric 体系
3. **世界存档能力同步上游**：世界列表条目新增世界图标与复制世界入口；支持 26.1 新存档格式（世界生成设置与玩家数据外置文件、难度设置等新字段）；新增 session.lock 锁检测，世界被占用时给出提示；NBT 读取支持 GZip / LZ4 Block 压缩自动检测
4. **光影管理 tab**：管理页新增光影管理，扫描版本 shaderpacks 目录的 zip 与文件夹形式光影包，支持导入、搜索过滤、多选删除、长按重命名与详情弹窗，可跳转下载页光影 tab；启停由游戏内光影模组（Iris/OptiFine 等）完成
5. **版本图标识别同步上游**：快照与预发布版显示命令方块图标

#### ⚡ 优化

1. **主题色透明度百分比显示**：透明度设置改以百分比呈现，更直观；FCLMenuView 选中色不再受主题透明度影响
2. 精简资源包页属性初始化与世界列表过滤判空

#### 🐛 修复

1. 修复 jre25 下 AWT 回退 headless：cacio17 更新至 jdk25 修复版构建，依赖 java.awt.Font 的模组不再启动即崩
2. 修复外接物理键盘输入重复：物理键盘字符随按键一次性下发
3. 修复定制 ROM 上控制器仓库搜索框回车崩溃：补 imeOptions 搜索动作

### English

#### ✨ New Features

1. **lwjgl3ify compatibility — GT New Horizons out of the box**: lwjgl3ify jars in the mods folder are detected automatically and their embedded relauncher config (RetroFuturaBootstrap main class, Java version requirement, the full --add-opens set and dependency closure) is merged into the instance version idempotently — re-merged after lwjgl3ify upgrades, with the original version JSON backed up before the first merge; embedded libraries get rewritten Maven sources, and the forgePatches artifact is restored offline from the jar; desktop-entry creation is disabled automatically to prevent silent exits on Android; a hint to switch to Auto (with ≥4GB RAM recommended) is shown when jre8 is forced
2. **Legacy Fabric loader installation**: Synced from upstream HMCL — the install page gained Legacy Fabric / Legacy Fabric API entries, mutually exclusive with Fabric by the presence of net.legacyfabric libraries, with the compatibility matrix, dependency bindings and version ranges aligned upstream; the launch chain routes legacyfabric through the fabric system
3. **World save capabilities synced from upstream**: World list entries now show world icons and a copy-world action; the new 26.1 save format is supported (external world-gen settings and player data files, new fields such as difficulty settings); session.lock detection warns when a world is in use; NBT reading auto-detects GZip / LZ4 Block compression
4. **Shader pack management tab**: The manage page gained a shader tab that scans the version's shaderpacks folder (zip files and folders), supporting import, search filtering, multi-select deletion, long-press rename and a detail dialog, with a shortcut to the download page's shader tab; enabling/disabling is left to in-game shader mods (Iris/OptiFine, etc.)
5. **Version icon recognition synced from upstream**: Snapshots and pre-release versions now show a command block icon

#### ⚡ Improvements

1. **Theme color transparency shown as a percentage**: More intuitive than raw values; the FCLMenuView selection color is no longer affected by theme transparency
2. Simplified resource pack page property initialization and world list filtering null checks

#### 🐛 Bug Fixes

1. Fixed AWT falling back to headless on jre25: cacio17 updated to a JDK 25 fixed build, so mods depending on java.awt.Font no longer crash on launch
2. Fixed duplicated input with external physical keyboards: physical keyboard characters are now sent together with key events in one pass
3. Fixed a crash when pressing enter in the controller repository search box on custom ROMs: an imeOptions search action was added

## [1.3.3.4] - 2026-09-23

### 中文

#### ✨ 新功能

1. **下载页资源收藏与分组**：下载列表左滑即可收藏资源，支持自定义分组（管理入口为分组区扳手图标）、分组筛选、多选与批量一键下载
2. **资源包管理页**：管理页新增资源包 tab，支持启用/禁用（写 options.txt）、导入、重命名、多选删除与搜索
3. **版本卡片快速切换**：长按主界面版本卡片弹出版本快速切换菜单（右侧启动按钮可直接切换并启动），数据与版本列表页共享会话快照；另新增首次使用的点击卡片引导提示（仅显示一次）
4. **皮肤模型开关**：新增 3D 皮肤层开关，禁用时第二层回落原版面片，状态随动画一起持久化；新增身体与腿部分离开关，关闭后上身贴合腿部

#### ⚡ 优化

1. **管理页与设置页 tab 图标化**：tab 标题旁显示对应图标，视觉更直观
2. **FCLTabLayout 滑动指示箭头**：tab 栏可左右滑动时在对应边缘显示指示箭头，提示还有未展示的内容
3. **控件转换器字段同步**：滑动联动与摇杆死区/前进锁字段支持双向映射

#### 🐛 修复

1. 修复 Cleanroom 字母键与聊天输入失效：补齐按键与字符事件成对发送
2. 修复导入含 null 的控制器 JSON 保存时崩溃：控件数据反序列化全链空安全加固
3. 修复新建控件组后因数据未标记加载完成而无法添加按键
4. 修复下载与收藏列表标题过长时来源徽标被挤出可视区：标题行改用 ConstraintLayout 保证徽标固定行尾

### English

#### ✨ New Features

1. **Download page favorites and groups**: Swipe left on download list items to favorite resources, with custom groups (manage via the wrench icon in the group area), group filtering, multi-select and one-tap batch download
2. **Resource pack management page**: A new resource pack tab in the manage page supports enabling/disabling (writes options.txt), importing, renaming, multi-select deletion and search
3. **Quick version switch on the version card**: Long-press the version card on the main screen to open a quick version switch menu (the button on the right switches and launches directly); the data shares a session snapshot with the version list page. A one-time guide hint for tapping the card was also added
4. **Skin model toggles**: A new 3D skin layer toggle — disabling it falls the second layer back to vanilla faces, with the state persisted alongside animations; a new body/leg separation toggle — when off, the upper body fits onto the legs

#### ⚡ Improvements

1. **Icons on manage and setting page tabs**: Tabs now show an icon next to the title for quicker recognition
2. **FCLTabLayout scroll indicator arrows**: When the tab bar can scroll left/right, indicator arrows appear at the corresponding edge to hint at hidden content
3. **Control converter field sync**: Swipe-chain linkage and joystick dead zone / forward-lock fields now support two-way mapping

#### 🐛 Bug Fixes

1. Fixed Cleanroom letter keys and chat input not working: key and character events are now sent in pairs
2. Fixed crashes when saving imported controller JSON containing nulls: null-safety hardening across the whole control-data deserialization chain
3. Fixed being unable to add keys after creating a new control group (the data was not marked as loaded)
4. Fixed the source badge being squeezed out of view on long download/favorite list titles: the title row now uses ConstraintLayout to keep the badge pinned to the end of the line

## [1.3.3.3] - 2026-09-18

### 中文

#### ✨ 新功能

1. **下载页聚合搜索**：CurseForge 与 Modrinth 双源并行搜索，结果交错合并并按标识/标题归一化去重，单源失败时自动降级只显示可用来源
2. **MultiMC 整合包导入**：同步上游 HMCL 实现，支持 natives 字符串键、本地库文件名推导、minecraftArguments 兼容等适配，可导入 lwj3ify 等特殊实例
3. **FCL 弹窗彩蛋**：点击启动游戏按保底概率触发

#### ⚡ 优化

1. **下载源体系跟进上游重构**：DownloadProvider 全链路对齐上游 HMCL，URL/URI 与组件类型模型精简
2. **版本列表会话级快照缓存**：命中快照即时显示、后台重算覆盖，切换页面不再等待；排序改用 GameVersionNumber 真实游戏版本号降序，手动刷新强制失效缓存
3. **主界面右菜单布局调整**：执行 Jar 功能移入 Java 管理对话框，右菜单更聚焦版本与账户
4. **渲染器选择体验**：对话框打开时自动定位到当前选中的渲染器
5. **FCLNumberSeekBar 轨道自绘**：数值文本两侧断开并圆角收口，视觉更完整
6. **主题派生色透明度独立设置**：主色全透明时背景不再不可见
7. **版本图标像素感知加载**：按图标尺寸切换缩放插值（小图最近邻、大图双线性），禁用密度预缩放解码，安装器、下载页等全部加载点统一，像素风图标放大不再发糊；更换 NeoForge 版本图标

#### 🐛 修复

1. 修复 SDL 复用窗口被提前销毁导致游戏崩溃
2. 修复 Controlify 环境无法呼出软键盘：SDL 输入法按渲染路径分流，仅 SDL 渲染激活时走 SDL 通道，其余回落原路径
3. 微软登录体验修复：登录结束或设备码轮询成功后自动关闭内嵌登录页，返回键直接退出不回退网页；修复 OAuth 事件监听残留导致堆叠多个登录页
4. 修复多任务返回后导航栏常驻遮挡底部按钮（对话框重获焦点时恢复沉浸标志）；编辑控件对话框背景补 10dp inset 恢复屏幕边缘间隔
5. 修复皮肤半透明像素体素化重叠产生的大量条纹，半透明回落零厚度面片呈现
6. 修复 SeekBar 行复用时 max/min 钳制回调误写数据
7. 修复下载源空缓存在后台线程早读导致的崩溃（DownloadProviders 改惰性查表）
8. 修复 goSetting 菜单已选中时不触发切页；usesGlobal 反序列化缺省值改为 true

### English

#### ✨ New Features

1. **Aggregated search on the download page**: CurseForge and Modrinth are searched in parallel, results are interleaved and deduplicated by normalized identifier/title, and a failing source degrades gracefully to the other
2. **MultiMC modpack import**: Synced from upstream HMCL, with adaptations for string-keyed natives, local library filename derivation, and minecraftArguments compatibility — imports special instances such as lwj3ify
3. **FCL easter egg dialog**: Triggered with a pity probability when launching the game

#### ⚡ Improvements

1. **Download provider system follows the upstream refactor**: The full DownloadProvider chain is aligned with upstream HMCL, with a leaner URL/URI and component-type model
2. **Session-level version list snapshot cache**: A cache hit shows instantly while recomputation runs in the background, so switching pages no longer waits; sorting now uses real game version numbers (GameVersionNumber) in descending order, and manual refresh invalidates the cache
3. **Main screen right menu layout reworked**: "Execute Jar" moved into the Java management dialog, keeping the right menu focused on versions and accounts
4. **Renderer selection UX**: The dialog now auto-scrolls to the currently selected renderer when opened
5. **Self-drawn FCLNumberSeekBar track**: The track breaks and rounds around the value text for a cleaner look
6. **Separate theme derived-color alpha setting**: The background no longer disappears when the theme color is fully transparent
7. **Pixel-aware version icon loading**: Scaling interpolation switches by icon size (nearest-neighbor for small icons, bilinear for large ones), density pre-scaling decoding is disabled, and all loading points (installer, download pages, etc.) are unified — pixel-art icons stay sharp when scaled up; the NeoForge version icon was replaced

#### 🐛 Bug Fixes

1. Fixed game crashes caused by SDL reused windows being destroyed early
2. Fixed the soft keyboard not opening with Controlify: SDL IME now routes by render path — the SDL channel is used only when SDL rendering is active, otherwise it falls back to the original path
3. Microsoft login fixes: the embedded login page now closes automatically when login finishes or device-code polling succeeds, and Back exits directly instead of navigating back through web pages; fixed stacked login pages caused by leaked OAuth event listeners
4. Fixed the navigation bar staying on top and covering bottom buttons after returning from multitasking (immersive flags are restored when dialogs regain focus); the control edit dialog background gains a 10dp inset to restore screen-edge spacing
5. Fixed heavy striping from overlapping semi-transparent voxels in skins — translucency now falls back to zero-thickness faces
6. Fixed SeekBar row reuse writing wrong data through max/min clamping callbacks
7. Fixed background crashes from an early read of the empty download-provider cache (DownloadProviders now uses lazy lookup)
8. Fixed goSetting not switching pages when already selected; the usesGlobal deserialization default is now true

## [1.3.3.2] - 2026-09-13

### 中文

#### ✨ 新功能

1. **游戏内复述功能恢复（TTS）**：libflite 桥接安卓系统 TTS，游戏复述改走系统语音引擎
2. **原生 JSound**：原生 libjsound.so 桥接 OpenAL，一套源码服务 jre8/17/21/25，修复 Forge 加载器下 Java Sound 失效
3. **控制布局编辑与运行时增强**：控件双角手柄缩放、悬浮操作栏、控件组管理面板与控件组复制、滑动链、摇杆死区与前进锁、全局控件不透明度
4. **控件编辑器重构为 Kotlin**：全面对齐游戏菜单视觉，修复吸附与编辑条问题，新增控件组复制
5. **游戏内右菜单重构**：顶部图标 Tab 直接显示分类内容；物品栏缩放移入手势页、控件不透明度移入左菜单、锁定/隐藏控件移入调试页
6. **渲染器版本上限调整**：判断/展示双轨版本号与 26.3 版本目录，修正各渲染器版本适配情况

#### ⚡ 优化

1. **解除帧率锁定**：游戏帧率不再锁定屏幕刷新率，启动时向系统投票设备最高刷新率；关闭垂直同步时交换间隔强制置 0 并切入 BufferQueue 异步模式
2. **JNA natives 分架构打包**：去 zip 化，改为分架构 natives 目录并随 APK 架构裁剪打包
3. **FCLNumberSeekBar 重构为 Kotlin**：轨道加粗为胶囊条、数值文本去除底衬，修复两端点击热区与显示位置不一致
4. **皮肤模型细节**：缩小腰部接缝间隙
5. **下载管理面板样式调整**

#### 🐛 修复

1. 修复游戏内无法解析 SRV 记录的问题
2. 修复使用 zink 启动 26.3+ 时无法自动回退 Vulkan
3. 修复 lwjgl-sdl 并入合并产物后与 Forge 模块解析的 split package 冲突
4. 修复插件卸载缺少 REQUEST_DELETE_PACKAGES 权限导致系统卸载器立即退出
5. 修复模组更新保留旧版本时切换后崩溃
6. 修复熄屏状态下打开启动器可能崩溃
7. 修复主题色带透明度时 ltColor/dkColor 透明度不跟随
8. 修复 ViewPager2 布局时误清输入框焦点导致的输入异常（FCLEditText 增加焦点恢复守卫）
9. 修复下载模组列表已安装标记不实时刷新：扫描完成后通知列表、下载成功回调触发重检、payload 局部绑定避免动画重播

#### 🔧 其他

1. 更新多语言翻译

### English

#### ✨ New Features

1. **In-game narration restored (TTS)**: libflite now bridges Android system TTS, so game narration uses the system speech engine
2. **Native JSound**: Native libjsound.so bridging OpenAL, one set of sources serving jre8/17/21/25, fixing Java Sound failures under the Forge loader
3. **Control layout editing and runtime enhancements**: Dual-corner handle scaling, floating action bar, control group management panel with group duplication, sliding chains, joystick dead zone and forward lock, global control opacity
4. **Control editor rewritten in Kotlin**: Fully aligned with the in-game menu visuals, fixed snapping and editing bar issues, added control group duplication
5. **In-game right menu rework**: Top icon tabs now show category content directly; hotbar scale moved to the gestures page, control opacity to the left menu, and lock/hide controls to the debug page
6. **Renderer version limits adjusted**: Dual-track version numbers for checking/display plus a 26.3 version catalog, with renderer compatibility corrected

#### ⚡ Improvements

1. **Frame rate unlocked**: The game frame rate is no longer locked to the screen refresh rate — the launcher votes for the device's maximum refresh rate at startup; with vsync off the swap interval is forced to 0 and the BufferQueue switches to async mode
2. **Per-ABI JNA natives packaging**: De-zipped, switched to per-ABI natives directories pruned together with the APK architecture
3. **FCLNumberSeekBar rewritten in Kotlin**: Track thickened into a capsule bar, value text background removed, and mismatched edge click hotspots/display positions fixed
4. **Skin model detail**: Narrowed the waist seam gap
5. **Download manager panel style refresh**

#### 🐛 Bug Fixes

1. Fixed SRV record resolution failing in game
2. Fixed failing to fall back to Vulkan when launching 26.3+ with zink
3. Fixed the split package conflict between the merged lwjgl-sdl artifact and Forge module resolution
4. Fixed plugin uninstall exiting immediately due to the missing REQUEST_DELETE_PACKAGES permission
5. Fixed a crash when switching mods kept as old versions after an update
6. Fixed a possible crash when opening the launcher while the screen is off
7. Fixed ltColor/dkColor alpha not following when the theme color has transparency
8. Fixed input anomalies caused by ViewPager2 layout clearing EditText focus (FCLEditText now guards focus restoration)
9. Fixed installed badges in the mod download list not refreshing in real time: the list is notified after scanning, download success callbacks trigger a re-check, and payload-based partial binding avoids animation replays

#### 🔧 Other

1. Updated translations

## [1.3.3.1] - 2026-09-08

### 中文

#### ✨ 新功能

1. **SDL3 集成**：集成 SDL3 输入/渲染，支持启动 Minecraft 26.3+；SDL 直通输入不再落入按键映射层
2. **插件管理功能**：设置页新增「插件管理」，统一扫描管理渲染器/驱动/native 库插件，支持禁用持久化；新增 RendererPlugin V2 支持与插件环境变量配置；插件管理页置顶 MioLibPatcher 管理项，支持启用/禁用与功能开关（配置对话框改 v2 风格，Sable Rapier 默认开启）
3. **皮肤 3D 预览重构**：改用 GLTF 模型 + 烘焙动画 + 体素化第二层
4. **手柄输入对齐**：首次手柄输入弹窗选择模式；「禁用手柄映射」改为「手柄控制」总开关（持久化，关闭时禁用模式选择）
5. **JSound 集成**：javax.sound → OpenAL 桥接集成到 lwjgl 共享源码，提升游戏音频兼容性
6. **控件转换器**：改用纯 Kotlin 实现并支持导入 ZL2 布局
7. **待机动画随机插播变体**：基础待机 8~15 秒后插播一个变体（避开上一次，播完回待机）
8. **游戏内菜单卡片化**：左右菜单条目卡片化，抽公共 MenuUi 卡片背景与间距
9. **下载页分类 tab 图标**：分类 tab 添加图标，并调整下载管理面板样式
10. **FCLSpinner 重写为自定义 View**：修复滑动页面指示器错乱与 listener 伪回调；文字随主题色着色（浅底对话框场景可关闭）；展开时箭头旋转 180° 过渡，选项弹窗增加下落淡入/上滑淡出动画
11. **语言切换新增**：日语、土耳其语、繁体中文（台湾）

#### ⚡ 优化

1. **Fabric 下载列表加载速度**：优化列表构建性能，缩短加载等待
2. **控制数据序列化改手写 JSON**：全面消除 Gson 递归解析；控制器保存任务合并，避免序列化任务风暴
3. **版本列表分类指示器**：改为 TabLayout 并自适应铺满
4. **选择类弹窗统一**：统一为 ItemSelectionDialog 卡片式风格；渲染器选择对话框改用卡片 item，统一行高并新增来源显示（内置/插件名），无版本范围时显示未知
5. **统一游戏日志分享逻辑**：附带 hs_err 崩溃日志并脱敏 accessToken
6. **IO 线程池扩容**：Schedulers.io() 线程数 4 调整为 8
7. **Turnip 驱动加载重写**：改为命名空间方案，提升驱动加载兼容性

#### 🐛 修复

1. 修复 SDL 函数经 dlsym 解析绕过 hook 导致的窗口复用不生效（解析出口改用代理）
2. 修复 SDL_EGL_LIBRARY 对系统 EGL 错误拼接启动器 native 路径
3. 修复导出 MCBBS 整合包因文件过多导致的 Out Of Memory
4. 修复皮肤预览渲染线程退出时 Choreographer 死线程崩溃
5. 修复联机对话框节点列表阻塞点击响应（改独立线程获取）
6. 修复插件 v2 环境变量配置不持久的问题
7. 修复崩溃页背景不随亮暗模式切换，暗色模式下背景与文字同色无法看清
8. 修复 RendererEnvDialog 的 FCLSpinner 深色模式文字与对话框背景同色
9. 修复检查更新时间戳比较精度不一致导致的首次误报（统一秒级精度）

#### 🔧 其他

1. 新增控制数据序列化回归测试
2. 接入 checkstyle 静态检查与 PR 自动评论机器人（规则适配现状）
3. 启用 core library desugaring，兼容 Java 9+ stdlib API
4. 删除「强制渲染器在大核上运行」功能
5. 更新 MioLibPatcher
6. 更新多语言翻译

### English

#### ✨ New Features

1. **SDL3 integration**: Integrated SDL3 input/rendering to support launching Minecraft 26.3+; SDL direct input no longer falls into the key-mapping layer
2. **Plugin manager**: New "Plugin management" in settings, scanning and managing renderer/driver/native plugins in one place with persisted enable/disable state; RendererPlugin V2 and per-plugin environment variable support; MioLibPatcher pinned to the top of the plugin page with enable/disable and feature toggles (config dialog restyled to v2, Sable Rapier enabled by default)
3. **Skin 3D preview rebuilt**: GLTF model + baked animations + voxelized overlay layer
4. **Gamepad input alignment**: Mode-selection prompt on first gamepad input; "disable gamepad mapping" replaced by a "gamepad control" master switch (persisted, disables mode selection when off)
5. **JSound integration**: javax.sound → OpenAL bridge integrated into the lwjgl shared sources for better in-game audio compatibility
6. **Control converter**: Rewritten in pure Kotlin with support for importing ZL2 layouts
7. **Idle animation variants**: A random variant is inserted after 8–15 seconds of base idle (avoiding the previous one, returning to idle when finished)
8. **In-game menu cards**: Left/right menu items are now card-styled, with a shared MenuUi card background and spacing
9. **Download page category tab icons**: Category tabs now show icons, and the download manager panel style is refreshed
10. **FCLSpinner rewritten as a custom view**: Fixed sliding indicator glitches and fake listener callbacks; text now tints with the theme (can be disabled on light-background dialogs); 180° arrow rotation when expanded, plus drop/fade window transition animations for the option popup
11. **New languages**: Japanese, Turkish and Traditional Chinese (Taiwan)

#### ⚡ Improvements

1. **Fabric download list speed**: Optimized list building for shorter waits
2. **Hand-written JSON for control data serialization**: Gson recursive parsing fully removed; controller save tasks merged to avoid serialization task storms
3. **Version list category indicator**: Migrated to TabLayout, filling the width adaptively
4. **Unified selection dialogs**: ItemSelectionDialog card-based style; the renderer selection dialog now uses card items with unified row height and a source column (built-in/plugin name), showing "unknown" when no version range exists
5. **Unified game log sharing**: hs_err crash logs are attached and access tokens are sanitized
6. **IO thread pool expanded**: Schedulers.io() thread count raised from 4 to 8
7. **Turnip driver loading rewritten**: Namespace-based scheme for better driver loading compatibility

#### 🐛 Bug Fixes

1. Fixed SDL window reuse not taking effect because dlsym-resolved functions bypassed hooks (proxy at the resolution exit)
2. Fixed SDL_EGL_LIBRARY wrongly appending the launcher native path to the system EGL
3. Fixed Out Of Memory when exporting MCBBS modpacks with too many files
4. Fixed a Choreographer dead-thread crash when the skin preview render thread exits
5. Fixed the multiplayer dialog node list blocking click response (now fetched on a dedicated thread)
6. Fixed plugin v2 environment variable configuration not persisting
7. Fixed the crash page background not following light/dark mode, leaving text unreadable in dark mode
8. Fixed FCLSpinner text in RendererEnvDialog matching the dialog background in dark mode
9. Fixed false update prompts caused by inconsistent timestamp precision (now compared at second precision)

#### 🔧 Other

1. Added regression tests for control data serialization
2. Introduced checkstyle static checks with a PR auto-comment bot (rules adapted to the current codebase)
3. Enabled core library desugaring for Java 9+ stdlib API compatibility
4. Removed the "force renderer onto big cores" feature
5. Updated MioLibPatcher
6. Updated translations

## [1.3.3.0] - 2026-09-02

### 中文

#### ✨ 新功能

1. **全局下载管理与前置依赖一键下载**：下载面板统一管理下载任务，标题行实时显示下载速度；下载模组时自动识别前置依赖并支持一键下载
2. **模组远程查询磁盘缓存**：指纹/详情/版本列表/分类结果落盘缓存，存储改用 SQLite，消除全量加载与写放大，大幅减少重复网络请求
3. **整合包安装实时进度**：解压与解析阶段上报实时进度，安装过程不再是无进展的黑盒
4. **任务等待过程可见**：版本列表刷新任务显示名称，安装加载器期间的联网等待不再表现为静默卡住
5. **下载面板实时速度**：标题行显示当前下载速度

#### ⚡ 优化

1. **下载稳定性**：重试间增加指数退避等待，连接超时从 8 秒调整为 10 秒
2. **懒加载控制布局**：控制器布局按键按需异步加载，优化加载速度
3. **MenuView 重写为 Kotlin**：优化触摸打开抽屉的判定
4. **模组查询细节优化**：CurseForge 大文件指纹改为流式计算避免 OOM（HMCL#6631）；Modrinth 指纹未命中（404）写入负缓存，消除重复白查与错误日志

#### 🐛 修复

1. 修复离线皮肤对话框取消时覆盖旧皮肤文件，现在点确认时才落位 SKIN_DIR
2. 修复取色拖动时部分设备卡死（主题刷新消息合并，避免高频重绘风暴）
3. 修复 NeoForge 版本列表对缺失 versions 字段未判空导致的崩溃
4. 修复控制器编辑模式视图组初始化时序问题（setup 阶段自动初始化，不再依赖菜单列表绑定兜底）
5. 修复任务对话框日志区在写日志的任务结束后不收起
6. 修复 Kotlin 2.4.10 产物 dex 时 metadata 解析崩溃（buildscript classpath 覆盖 R8 9.4.17）
7. 修复前置解析的 Stream.toList 在低版本设备的兼容性问题

#### 🔧 其他

1. 模组数据类 record 化并迁移 kotlinx.serialization，根治缺失字段 NPE
2. 文件选择回调迁移 SelectedFile，统一 content 与本地路径处理
3. 更新 MioLibPatcher
4. 工具链升级：Kotlin Gradle 插件 2.4.10、Gradle 8.14.4
5. 更新多语言翻译（日语、繁中 HK、土耳其语等，来自 Weblate）

### English

#### ✨ New Features

1. **Global download manager & one-tap prerequisite download**: The download panel now manages download tasks centrally with real-time speed in the title row; mod prerequisite dependencies are detected automatically and can be downloaded with one tap
2. **Disk cache for remote mod queries**: Fingerprints/details/version lists/categories are cached on disk, now backed by SQLite, eliminating full in-memory loads and write amplification and greatly reducing repeated network requests
3. **Real-time modpack install progress**: The unzip and parse stages now report live progress instead of an unresponsive wait
4. **Visible task waits**: Version list refresh tasks display their names, so the network wait while installing loaders no longer looks like a silent hang
5. **Live download speed**: The download panel title row shows the current download speed

#### ⚡ Improvements

1. **Download stability**: Exponential backoff waits between retries; connection timeout raised from 8 to 10 seconds
2. **Lazy controller layout loading**: Controller layout keys load asynchronously on demand, speeding up loading
3. **MenuView rewritten in Kotlin**: Improved touch-open drawer detection
4. **Mod query refinements**: CurseForge fingerprints of large files are now computed in a streaming fashion to avoid OOM (HMCL#6631); Modrinth fingerprint misses (404) are negatively cached, eliminating repeated futile lookups and error logs

#### 🐛 Bug Fixes

1. Fixed the offline skin dialog overwriting the old skin file on cancel; the skin file is now only written on confirm
2. Fixed freezing on some devices while dragging the theme color picker (theme refresh messages are merged to avoid high-frequency redraw storms)
3. Fixed a crash from NeoForge version lists missing the versions field
4. Fixed controller edit-mode view group initialization timing (auto-initialized during setup instead of relying on the menu-list binding fallback)
5. Fixed the task dialog log area not collapsing after the logging task finishes
6. Fixed a dex metadata parsing crash for Kotlin 2.4.10 output (buildscript classpath now pins R8 9.4.17)
7. Fixed a compatibility issue with Stream.toList in prerequisite parsing on older devices

#### 🔧 Other

1. Mod data classes record-ized and migrated to kotlinx.serialization, eliminating missing-field NPEs at the root
2. File-selection callbacks migrated to SelectedFile, unifying content URI and local path handling
3. Updated MioLibPatcher
4. Toolchain upgrades: Kotlin Gradle plugin 2.4.10, Gradle 8.14.4
5. Updated translations (Japanese, Traditional Chinese HK, Turkish, etc., via Weblate)

## [1.3.2.9] - 2026-08-29

### 中文

#### ✨ 新功能

1. **微软登录实时显示认证进度**：登录过程中实时显示 Xbox 认证、档案获取等各阶段进度，不再只有转圈
2. **语言切换立即生效**：切换语言后重建 Activity 直接应用新语言，移除"重启后生效"提示
3. **设置项分组显示**：启动器设置页的主题/背景/游戏内等设置、版本设置页的渲染相关项分别连成组并带次要主题色分隔线，关于页链接行同样合并分组
4. **深色模式主要主题色**：新增深色模式下的主色调，设置页操作按钮改为图标按钮
5. **运行时安装详细进度**：运行时安装页逐条目显示"正在复制 xxx"等文件级进度
6. **未选账户启动引导**：启动游戏未选中账户时改为提示并跳转账户管理页

#### ⚡ 优化

1. **游戏内菜单重构**：重构为 RecyclerView 多级菜单
2. **安装器进程通信改文件轮询**：通过退出码文件与日志增量读取通信，日志实时显示；修复多次创建安装进程时的卡死与误杀，进程超时后自动重启 :jvm 重跑同一命令
3. **内置浏览器缓存策略**：改为默认缓存策略，退出时不再清除缓存

#### 🐛 修复

1. 修复切换游戏目录后模组下载位置与推荐版本未跟随新目录
2. 修复反复安装后 View 树泄漏（TaskDialog 任务监听引用链与临时页动画结束回调不执行），消除累积卡顿
3. 修复版本设置页输入框失焦（列表误重建），FCLEditText 迁移 Kotlin 并防御部分定制 ROM 焦点前进崩溃
4. 修复布局编辑关闭后按键位置偏移（千分比换算向下截断导致相邻按键贴住）
5. 修复设置页 Spinner 绑定伪回调误触发选中逻辑导致主题模式切换卡顿
6. 修复整合包导出文件选择页滚动时监听器与双向绑定累积导致的 OOM
7. 修复外部应用调用启动器安装整合包时崩溃
8. 修复游标抓取状态回调的竞态与空指针隐患
9. 修复游戏启动时未应用 FPS/内存显示与持续性能模式开关
10. 修复版本设置页控制器未初始化时显示默认名称、FCLNumberSeekBar 设置进度未同步保存
11. 调整下载页搜索框输入法全屏行为

#### 🔧 其他

1. 移除自定义 UUID 功能，游戏启动始终使用账户 UUID
2. 移除"清除缓存"设置项及相关字符串资源，创建账户对话框移除 TabLayout 切换
3. 禁用主界面 ViewPager2 鼠标滚轮翻页
4. 下载页游戏目录/版本与已安装标记改为动态获取，移除已无消费的快照链
5. 显式声明代码直接使用的传递依赖（core-ktx/lifecycle/recyclerview/coroutines），补全 README 相关项目与依赖清单
6. 清理模块合并后的死代码与重复启动逻辑

### English

#### ✨ New Features

1. **Real-time Microsoft login progress**: Each authentication stage (Xbox auth, profile fetch, etc.) is now shown live during login instead of a bare spinner
2. **Instant language switching**: Activities are recreated to apply the new language immediately; the "restart to apply" hint is removed
3. **Grouped settings items**: Related settings are grouped with secondary-theme-color dividers — theme/background/in-game groups on the launcher settings page, renderer-related items on the version settings page, and merged link groups on the about page
4. **Dark-mode primary theme color**: Added a primary color for dark mode; settings page action buttons are now icon buttons
5. **Detailed runtime installation progress**: The runtime installation page shows per-file progress such as which file is being copied
6. **No-account launch guidance**: Starting a game without a selected account now shows a prompt and jumps to the account management page

#### ⚡ Improvements

1. **In-game menu refactored**: Rebuilt as a RecyclerView multi-level menu
2. **Installer process communication via file polling**: Communicates through an exit-code file with incremental log reading for real-time log display; fixed hangs and wrong-process kills when creating installer processes repeatedly, with automatic :jvm restart and command retry on timeout
3. **Built-in browser caching**: Now uses the default caching policy and no longer clears the cache on exit

#### 🐛 Bug Fixes

1. Fixed mod download location and recommended version not following the newly selected game directory
2. Fixed view tree leaks after repeated installations (TaskDialog task-listener chain and temp-page animation end callbacks never running), eliminating accumulated jank
3. Fixed version settings page input focus loss (spurious list rebuild); FCLEditText migrated to Kotlin with a guard against the focus-advance crash on some custom ROMs
4. Fixed key position offset after closing the layout editor (truncating the permille conversion made adjacent keys stick together)
5. Fixed theme mode switching jank caused by settings-page spinner pseudo-callbacks falsely triggering selection logic
6. Fixed an OOM in the modpack export file picker caused by listeners and bidirectional bindings accumulating while scrolling
7. Fixed a crash when external apps invoke the launcher to install a modpack
8. Fixed a race condition and NPE risk in cursor grab state callbacks
9. Fixed FPS/memory display and sustained performance mode toggles not being applied at game launch
10. Fixed default controller name display when not initialized on the version settings page, and FCLNumberSeekBar not syncing/saving its progress
11. Adjusted the download page search box IME fullscreen behavior

#### 🔧 Other

1. Removed the custom UUID feature; game launch always uses the account UUID
2. Removed the "clear cache" setting and its string resources; removed the TabLayout switch from the create-account dialog
3. Disabled ViewPager2 mouse-wheel page switching on the main UI
4. Download page game directory/version and installed markers are now fetched dynamically; the unused snapshot chain was removed
5. Explicitly declared directly-used transitive dependencies (core-ktx/lifecycle/recyclerview/coroutines); completed the README project and dependency list
6. Cleaned up dead code and duplicate launch logic left over from the module merge

## [1.3.2.8] - 2026-08-24

### 中文

#### ✨ 新功能

1. **启动页显示加载信息与进度条**：SplashActivity 改用 viewBinding，加载期间展示加载状态与进度反馈
2. **设置页 tab 随内容滚动收起/展开**：AppBarLayout 效果，滚动页面时 tab 自动收起、上滑恢复
3. **设置项行下方新增作用描述**：为设置项补充说明文字，方便了解设置作用
4. **下载页 tab 切换添加过渡动画**：tab 与模式页内容更新均淡入过渡
5. **右侧菜单手势交互**：支持双指滑动切换与手势显示/隐藏，隐藏时皮肤预览位置固定
6. **LWJGL GLFW 补充 glfwGetWindowPos stub**：窗口位置恒为 0,0

#### ⚡ 优化

1. **主界面 UI 架构重构（ViewPager2）**：UIManager 改用 ViewPager2 承载 8 个 UI 页面，页面随回收销毁不保留状态；页面切换统一为淡入上滑过渡动画；主界面禁用滑动手势仅通过菜单切换，避免与页面内纵向滚动冲突
2. **下载页全面优化**：5 个下载模式共享单个布局实例，tab 切换经 ViewModel 恢复状态；列表布局轻量化（线性排列、去 marquee）；图标限制 90x90 解码尺寸、快速滑动时暂停加载，消除全尺寸解码 GC 停顿；Mod 翻译数据后台预热，避免首次 bind 主线程解析
3. **设置页/版本设置页重构为 RecyclerView 行级复用**
4. **Profile/VersionSetting/Theme 完成 fakefx 迁移**：Profile 重构为 Kotlin 移除 fakefx，Profiles.selectedProfile 迁移 Repository 单例 + StateFlow，selectedVersion 迁移 StateFlow；VersionSetting 改用普通类型字段；Theme/ThemeEngine 重构为 Kotlin + StateFlow，主题存储从 SharedPreferences 迁移 DataStore
5. **模块合并与代码清理**：FCLauncher 与 FCLCore 模块整体并入 FCL；移除 FCLPath.CONTEXT，全局 Context 改用 FCLApp.getAppContext()/getActivity()；AndroidUtils 迁移至 com.mio.util 顶层函数；getLocalizedText 静态 key 迁移至 R.string；删除 DisplayAnimUtils 等死代码
6. **版本列表加载提速**：解析与资源缓存、切换 profile 保留缓存；Mod 数统计移入加载流程，避免滑动时主线程目录 IO
7. **下载页搜索框优化**：imeOptions 组合 flagNoFullscreen，消除 AutofillManager 日志刷屏
8. **界面细节优化**：圆角统一 8dp、页面 tab 背景改为顶部圆角、左侧菜单点击播放选中动画、临时页返回时下层内容上滑进入过渡
9. **更新 libcc.so**：方向控件统一转 ZL2 摇杆并修正 sizeType
10. **更新 LWJGL 3.3.3/3.4.1 合并产物**：含 glfwGetWindowPos stub；移除运行时 jsr305.jar，解决与 java.annotation 模块的包冲突

#### 🐛 修复

1. 修复切换版本后退出启动器版本回退（selectedVersion 变化未触发配置保存）
2. 修复版本列表并发崩溃、配置保存刷屏与空版本设置 NPE
3. 修复模组管理页往返切换时全量重扫模组导致的主线程 ANR
4. 修复亮暗模式切换不生效，主题切换不再依赖 Activity 重建
5. 修复主界面销毁后主题刷新回调加载崩溃，主题回调改弱引用修复页面回收后视图泄漏
6. 修复快速滑动/切换页面时控件首帧闪白（registerEvent 改为同步执行）
7. 修复离线账户披风加载 NPE
8. 修复主界面版本图标放大显示不完全（共享 Drawable 实例 bounds 互相污染）
9. 修复下载页重建后首次切换模式列表空白（复用缓存 adapter 时补设 LayoutManager）
10. 修复下载列表图标全尺寸解码 GC 卡顿、图片加载完成触发布局重排、切换模式时滑入动画重播
11. 修复下载页切换 tab 时临时页覆盖层遮挡新页面，多层临时页透明背景透出
12. 修复页面切换/ViewPager 切换闪烁（重复 dispatch 当前页、平滑滑动后淡入闪烁）
13. 修复监听回调内增删监听导致的并发修改崩溃（遍历前复制列表）
14. 修复 Profile/版本监听累积泄漏（新增 Profiles.unregisterVersionsListener），切换 profile 时取消旧加载
15. 修复控制器列表项 inflate 时提前 attachToRoot 的问题，控制器截图按原始分辨率加载避免预览模糊
16. 修复 SmoothFont 选择字体后重启字体缩放错误
17. 修复 VersionInstallInfoPage 选择安装器版本后条目未刷新
18. 修复 Files 目录流未关闭导致的资源泄漏，LWJGL 版本路径补空值防护

#### 🔧 其他

1. 更新多语言翻译（德、波斯、葡、俄、乌、越、繁中等）
2. 新增重构内容的 androidTest 仪器测试

### English

#### ✨ New Features

1. **Loading info and progress bar on the Splash screen**: SplashActivity now uses viewBinding and shows loading status with progress feedback
2. **Settings tab collapses/expands with content scroll**: AppBarLayout effect — the tab hides while scrolling and reappears when scrolling up
3. **Usage descriptions below setting items**: Explanatory text added under settings for easier understanding
4. **Transition animation for download page tab switching**: Tab and mode page content updates fade in
5. **Right-side menu gesture interaction**: Two-finger swipe switching and gesture-based show/hide, with the skin preview position fixed when hidden
6. **LWJGL GLFW glfwGetWindowPos stub added**: Window position is always 0,0

#### ⚡ Improvements

1. **Main UI architecture refactored (ViewPager2)**: UIManager now hosts the 8 UI pages with ViewPager2; pages are destroyed on recycle without keeping state; page transitions unified to fade-in & slide-up animations; swipe gesture disabled on the main UI (switching only via the menu) to avoid conflicts with in-page vertical scrolling
2. **Download page fully optimized**: The 5 download modes share a single layout instance with tab switching state restored via ViewModel; lighter list layouts (linear arrangement, no marquee); icons decoded at a 90x90 limit and image loading paused while scrolling fast, eliminating GC hitches from full-size decoding; Mod translation data pre-warmed in the background to avoid main-thread parsing on first bind
3. **Settings/version settings pages refactored to RecyclerView row-level reuse**
4. **Profile/VersionSetting/Theme completed the fakefx migration**: Profile refactored to Kotlin without fakefx, Profiles.selectedProfile migrated to a Repository singleton + StateFlow, selectedVersion migrated to StateFlow; VersionSetting uses plain fields; Theme/ThemeEngine refactored to Kotlin + StateFlow with theme storage migrated from SharedPreferences to DataStore
5. **Module merge and code cleanup**: FCLauncher and FCLCore modules merged into FCL; FCLPath.CONTEXT removed, global Context now uses FCLApp.getAppContext()/getActivity(); AndroidUtils moved to com.mio.util top-level functions; getLocalizedText static keys migrated to R.string; dead code like DisplayAnimUtils removed
6. **Version list loading speedup**: Parsing and resource caching, cache kept when switching profiles; mod count statistics moved into the loading flow to avoid main-thread directory IO while scrolling
7. **Download page search box optimization**: imeOptions combined with flagNoFullscreen to eliminate AutofillManager log spam
8. **UI detail polish**: Unified 8dp corner radius, top-rounded page tab backgrounds, left menu click selection animation, lower content slides up when returning from a temp page
9. **libcc.so updated**: Direction controls unified to the ZL2 joystick with sizeType fixed
10. **LWJGL 3.3.3/3.4.1 merged artifacts updated**: Including the glfwGetWindowPos stub; removed the runtime jsr305.jar to resolve the package conflict with java.annotation

#### 🐛 Bug Fixes

1. Fixed the version reverting after exiting the launcher (selectedVersion change not triggering config save)
2. Fixed concurrent crashes in the version list, config save spam and an NPE on empty version settings
3. Fixed a main-thread ANR caused by a full mod rescan when navigating back and forth in the mod management page
4. Fixed light/dark mode switching not taking effect; theme switching no longer depends on Activity recreation
5. Fixed a crash when theme refresh callbacks load after the main UI is destroyed; theme callbacks now use weak references to fix view leaks after page recycle
6. Fixed first-frame white flash on controls when swiping/switching pages quickly (registerEvent now runs synchronously)
7. Fixed an offline account cape loading NPE
8. Fixed version icons on the main UI being enlarged (shared Drawable instances polluting each other's bounds)
9. Fixed the blank mode list on the first switch after the download page rebuilds (LayoutManager re-set when reusing the cached adapter)
10. Fixed GC hitches from full-size icon decoding in the download list, layout reflow triggered by image load completion and slide-in animation replaying on mode switch
11. Fixed temp pages covering the new page when switching tabs in the download page and transparent backgrounds showing through with nested temp pages
12. Fixed page/viewpager transition flicker (duplicate dispatch of the current page, fade-in flicker after smooth sliding)
13. Fixed a ConcurrentModificationException from adding/removing listeners inside callbacks (list copied before iteration)
14. Fixed accumulating Profile/version listener leaks (Profiles.unregisterVersionsListener added) and cancelled stale loads when switching profiles
15. Fixed controller list items being attachToRoot too early during inflation; controller screenshots now load at original resolution to avoid blurry previews
16. Fixed SmoothFont font scaling errors after restarting when a font is selected
17. Fixed VersionInstallInfoPage items not refreshing after selecting an installer version
18. Fixed resource leaks from unclosed Files directory streams; added null protection for LWJGL version paths

#### 🔧 Other

1. Updated multilingual translations (German, Persian, Portuguese, Russian, Ukrainian, Vietnamese, Traditional Chinese, etc.)
2. Added androidTest instrumentation tests for the refactoring

## [1.3.2.7] - 2026-08-19

### 中文

#### ✨ 新功能

1. **接入 Weblate 本地化翻译**：接入 Weblate 平台，翻译协同更新更高效

#### ⚡ 优化

1. **FCLLibrary 模块整体并入 FCL 模块**：源码/资源/Manifest 合并，减少模块依赖与构建复杂度
2. **布局加载改为同步**：移除 AsyncLayoutInflater，布局统一同步加载，避免异步加载带来的布局问题
3. **移除 UIListener 回调接口与 UIManager.init 回调参数**：简化 UI 生命周期管理代码

#### 🐛 修复

1. 修复损坏的压缩文件抛 ZipError 导致的崩溃，避免整合包安装失败
2. 修复删除账户弹窗内容文字异常（#1752）
3. 修复 GLFW 上下文版本探测问题：仅当驱动版本更高时才覆盖上下文版本，放宽 minor 下界并统一上界
4. 更新 LWJGL 3.3.3/3.4.1 合并产物，修复使用部分模组后启动游戏画面无法显示的问题
5. 修复世界列表条目上下间距过大的问题

### English

#### ✨ New Features

1. **Integrated Weblate localization**: Connected the project to Weblate for more efficient collaborative translation updates

#### ⚡ Improvements

1. **Merged the FCLLibrary module into FCL**: Sources, resources and manifest are unified to reduce module dependencies and build complexity
2. **Synchronous layout inflation**: Removed AsyncLayoutInflater so layouts are always inflated synchronously, avoiding layout issues caused by async inflation
3. **Removed the UIListener callback interface and UIManager.init callback parameter**: Simplified UI lifecycle management code

#### 🐛 Bug Fixes

1. Fixed a crash caused by corrupted archives throwing ZipError, preventing modpack installation failures
2. Fixed abnormal text in the account deletion dialog (#1752)
3. Fixed GLFW context version detection: only override the context version when the driver version is higher, relaxed the minor lower bound and unified the upper bound
4. Updated LWJGL 3.3.3/3.4.1 merged artifacts, fixed the game screen not displaying after using certain mods
5. Fixed excessive vertical spacing between world list items

## [1.3.2.6] - 2026-08-14

### 中文

#### ✨ 新功能

1. **损坏的模组文件支持确认删除**：模组文件损坏时弹窗提示，支持确认后删除，避免手动去文件管理器清理

#### ⚡ 优化

1. **模组列表增量加载优化**：扫描过程中边扫描边分批显示，筛选时不再重新扫描，模组多时列表响应更快
2. **账号皮肤上传改为协程实现**：不再使用 Task 异步系统，逻辑更简洁清晰
3. **移除 NG-GL4ES 子模块**：渲染器改用独立项目（NG-GL4ES）的预构建产物，不再以子模块形式依赖源码

#### 🐛 修复

1. 修复部分设备 F3 页面 CPU 显示为 Unknown 的问题
2. 修复部分渲染错误（#1747）
3. 修复 GLFW 窗口上下文创建失败时导致的崩溃
4. 修复 LWJGL freetype 库从打包 natives 目录加载的问题
5. 损坏的模组文件跳过并提示，避免整个模组列表加载失败

### English

#### ✨ New Features

1. **Confirmation dialog for corrupted mod files**: Corrupted mods now show a prompt with the option to delete them, so users no longer need to clean up files manually

#### ⚡ Improvements

1. **Incremental mod list loading**: Mods are now scanned and displayed in batches, and filtering no longer rescans the whole list, making large mod lists much more responsive
2. **Account skin upload reimplemented with coroutines**: Replaced the Task async system with coroutines for cleaner logic
3. **Removed the NG-GL4ES submodule**: The renderer now uses prebuilt artifacts from the standalone NG-GL4ES project instead of vendoring its source

#### 🐛 Bug Fixes

1. Fixed F3 page CPU showing "Unknown" on some devices
2. Fixed some rendering errors (#1747)
3. Fixed a crash when GLFW window context creation fails
4. Fixed LWJGL freetype library loading from the packaged natives directory
5. Corrupted mod files are now skipped with a prompt instead of failing the entire mod list
## [1.3.2.5] - 2026-08-12

### 中文

#### ✨ 新功能

1. **支持 LWJGL 3.3.3 / 3.4.1 双版本**：彻底移除旧 LWJGL-Pojav 模块，改为基于官方 LWJGL 合并 Android 源码的构建方式，两个版本按需切换；新增 3.4.1 Vulkan 模块支持
2. **GLFW 桥延迟初始化**：GLFW 初始化推迟到真正需要时进行，并补充了 3.4.1 版本缺失的 API
3. **删除仿基岩触控相关功能**：移除历史遗留的仿基岩触控支持，简化代码与界面

#### ⚡ 优化

1. **模组列表远程信息加载优化**：远程信息缓存复用 + 可见条目优先加载，浏览模组列表更流畅
2. **FCLConfig 迁移 Kotlin**：配置类迁移至 Kotlin 并接入 LWJGL natives 路径管理
3. **mod 元数据读取迁移**：从 ZipFileTree 迁移到 zipfs，统一走混合编码兼容的压缩文件系统
4. **jre_launcher 日志改进**：改用 FCL_LOG 统一日志输出

#### 🐛 修复

1. 修复游戏设置页面中游戏参数与 Java 虚拟机参数无法通过长按设置为空的问题（#1728）
2. 修复混合编码 zip 解压时条目名解码错误导致的 NoSuchFileException
3. 修复 LWJGL 构建流程问题、IDE 中 LWJGL 模块类意外报错的问题
4. 同步 GLCapabilities 与 Amethyst 实现，同步 JNI 与新版 LWJGL 接口
5. LWJGL natives 按架构过滤支持命令行 `-Darch` 覆盖
6. 完善 LWJGL 双版本类路径与库过滤逻辑
7. ProcessService 对空 command 增加兜底处理
8. 同步 Amethyst JNI 修复并重构窗口尺寸事件上报
9. 修复 freetype 库名引用，改为相对名
10. 更新 Java 25 网盘下载链接

#### 🔧 其他

1. 原生代码布局向 Amethyst-Android 对齐：JVM 钩子提取到 `jvm_hooks/` 目录、`awt_bridge.c` 移至 jni 根目录、linkerhook 重写为 C 并合并驱动加载到 egl_bridge
2. 更新 MioLibPatcher、Java 25、vulkan 3.4.1 模块等运行时组件
3. 更新多语言字符串资源

### English

#### ✨ New Features

1. **Dual LWJGL support (3.3.3 / 3.4.1)**: Removed the old LWJGL-Pojav module entirely and switched to a build based on official LWJGL merged with Android sources; both versions can be used on demand, with new Vulkan module support for 3.4.1
2. **Delayed GLFW bridge initialization**: GLFW is now initialized lazily when actually needed, with missing 3.4.1 APIs added
3. **Removed bedrock-style touch controls**: Dropped the legacy bedrock-style touch control feature to simplify the codebase and UI

#### ⚡ Improvements

1. **Mod list remote info loading optimized**: Remote info is now cached and reused, with visible items loaded first for smoother browsing
2. **FCLConfig migrated to Kotlin**: Configuration class migrated to Kotlin and integrated with LWJGL natives path management
3. **Mod metadata reading migrated**: Moved from ZipFileTree to zipfs, unified on a mixed-encoding-compatible zip filesystem
4. **jre_launcher logging improved**: Switched to unified FCL_LOG output

#### 🐛 Bug Fixes

1. Fixed game arguments and Java VM arguments being unable to be cleared via long-press on the game settings page (#1728)
2. Fixed NoSuchFileException caused by entry name decoding errors when extracting mixed-encoding zips
3. Fixed LWJGL build pipeline issues and unexpected IDE errors from LWJGL module classes
4. Synced GLCapabilities with the Amethyst implementation and synced JNI with the new LWJGL interfaces
5. LWJGL natives per-architecture filtering now honors the `-Darch` command-line override
6. Improved dual-version LWJGL classpath and library filtering
7. Added fallback handling for empty commands in ProcessService
8. Synced Amethyst JNI fixes and reworked window size event reporting
9. Fixed freetype library name reference to use a relative name
10. Updated Java 25 netdisk download links

#### 🔧 Other

1. Native code layout aligned with Amethyst-Android: JVM hooks moved to `jvm_hooks/`, `awt_bridge.c` moved to the jni root, linkerhook rewritten in C with driver loading merged into egl_bridge
2. Updated runtime components: MioLibPatcher, Java 25, Vulkan 3.4.1 module
3. Updated multilingual string resources

