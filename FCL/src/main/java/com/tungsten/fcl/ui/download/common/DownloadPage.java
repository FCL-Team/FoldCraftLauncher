package com.tungsten.fcl.ui.download.common;

import static com.tungsten.fcl.ui.download.DownloadUI.PAGE_ID_DOWNLOAD_MOD;
import static com.tungsten.fcl.ui.download.DownloadUI.PAGE_ID_DOWNLOAD_MODPACK;
import static com.tungsten.fcl.ui.download.DownloadUI.PAGE_ID_DOWNLOAD_RESOURCE_PACK;
import static com.tungsten.fcl.ui.download.DownloadUI.PAGE_ID_DOWNLOAD_SHADER_PACK;
import static com.tungsten.fcl.ui.download.DownloadUI.PAGE_ID_DOWNLOAD_WORLD;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ScrollView;
import android.widget.Toast;

import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.tungsten.fcl.R;
import com.tungsten.fcl.databinding.PageDownloadBinding;
import com.tungsten.fcl.game.LocalizedRemoteModRepository;
import com.tungsten.fcl.setting.DownloadProviders;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fcl.ui.UIManager;
import com.tungsten.fcl.ui.download.TranslationDialog;
import com.tungsten.fcl.ui.version.Versions;
import com.mio.download.DownloadManager;
import com.mio.data.ModsChanged;
import com.mio.util.AndroidUtilKt;
import com.tungsten.fclcore.download.DownloadProvider;
import com.tungsten.fclcore.download.LibraryAnalyzer;
import com.tungsten.fclcore.fakefx.beans.InvalidationListener;
import com.tungsten.fclcore.fakefx.beans.property.BooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.IntegerProperty;
import com.tungsten.fclcore.fakefx.beans.property.ListProperty;
import com.tungsten.fclcore.fakefx.beans.property.ObjectProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleBooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleIntegerProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleListProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleObjectProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleStringProperty;
import com.tungsten.fclcore.fakefx.beans.property.StringProperty;
import com.tungsten.fclcore.fakefx.collections.FXCollections;
import com.tungsten.fclcore.mod.ModLoaderType;
import com.tungsten.fclcore.mod.ModDependenciesResolver;
import com.tungsten.fclcore.mod.ModManager;
import com.tungsten.fclcore.mod.LocalModFile;
import com.tungsten.fclcore.mod.RemoteMod;
import com.tungsten.fclcore.mod.RemoteModRepository;
import com.tungsten.fclcore.mod.curse.CurseAddon;
import com.tungsten.fclcore.mod.curse.CurseForgeRemoteModRepository;
import com.tungsten.fclcore.mod.modrinth.ModrinthRemoteModRepository;
import com.tungsten.fclcore.task.FileDownloadTask;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskExecutor;
import com.tungsten.fclcore.util.Lang;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.StringUtils;
import com.tungsten.fclcore.util.io.NetworkUtils;
import com.tungsten.fcllibrary.component.dialog.EditDialog;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;
import com.tungsten.fcllibrary.component.ui.FCLPage;
import com.tungsten.fcllibrary.component.view.FCLButton;
import com.tungsten.fcllibrary.component.view.FCLEditText;
import com.tungsten.fcllibrary.component.view.FCLImageButton;
import com.tungsten.fcllibrary.component.view.FCLProgressBar;
import com.tungsten.fcllibrary.component.view.FCLSpinner;
import com.tungsten.fcllibrary.component.view.FCLTextView;
import com.tungsten.fcllibrary.util.LocaleUtils;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.stream.Collectors;

import kotlin.Unit;

/**
 * 下载页：5 个下载模式（Mod/整合包/资源包/世界/光影）共享同一个页面实例，
 * 通过 {@link #switchType(int)} 切换 repository、下载回调与特有控件，
 * 各模式的搜索状态由 ViewModel 按页面 id 保存，切回时直接恢复。
 * 下载源支持聚合（CurseForge + Modrinth 并行检索、交错合并）或单源检索。
 */
public class DownloadPage extends FCLPage implements View.OnClickListener {

    private static final int SEARCH_PAGE_SIZE = 30;

    private int pageId = PAGE_ID_DOWNLOAD_MOD;
    /** switchType 是否执行过：新建实例的 pageId 字段默认值（MOD 模式）不代表已完成初始化，仓库/回调仍为 null */
    private boolean typeInitialized;
    protected RemoteModRepository repository;
    /** 聚合搜索使用的两个固定源仓库（仅本地化模式构建） */
    private LocalizedRepository aggregateCurseRepository;
    private LocalizedRepository aggregateModrinthRepository;
    private RemoteModVersionPage.DownloadCallback callback;
    private final IntegerProperty pageOffset = new SimpleIntegerProperty(0);
    private final IntegerProperty pageCount = new SimpleIntegerProperty(-1);
    protected final BooleanProperty supportChinese = new SimpleBooleanProperty();
    protected final ListProperty<String> downloadSources = new SimpleListProperty<>(this, "downloadSources", FXCollections.observableArrayList());
    protected final StringProperty downloadSource = new SimpleStringProperty();
    private final StringProperty gameVersion = new SimpleStringProperty(this, "gameVersion", "");
    private final ObjectProperty<Object> category = new SimpleObjectProperty<>(this, "category", null);
    private final ObjectProperty<RemoteModRepository.SortType> sortType = new SimpleObjectProperty<>(this, "sortType", RemoteModRepository.SortType.POPULARITY);
    /** 各模式当前在途搜索任务（按页面 id 存放，切换模式不打断其他模式的请求） */
    private final Map<Integer, TaskExecutor> searchExecutors = new HashMap<>();
    private Runnable retrySearch;
    private RemoteModListAdapter adapter;

    private ScrollView searchLayout;

    private FCLEditText nameEditText;
    private FCLTextView sourceText;
    private FCLSpinner<String> sourceSpinner;
    private FCLSpinner<String> gameVersionSpinner;
    private FCLSpinner<String> categorySpinner;
    /** 分类数据（与 spinner 显示的本地化文本按下标对应）：本地化模式为 DownloadCategory，世界模式为 CategoryIndented */
    private final ArrayList<Object> categoryData = new ArrayList<>();
    private FCLSpinner<String> sortSpinner;
    private final ArrayList<String> versionList = new ArrayList<>();

    private FCLButton search;
    private FCLButton installModpack;
    private FCLButton translate;
    private LinearLayoutCompat listLayout;
    private FCLTextView page;
    private FCLButton next;
    private FCLButton previous;
    private FCLButton first;
    private FCLButton last;
    private RecyclerView recyclerView;
    private FCLProgressBar progressBar;
    private FCLImageButton retry;

    protected PageDownloadBinding binding;
    protected ModLoaderType selectedModLoader;
    private final DownloadProvider downloadProvider;
    /**
     * 搜索状态（挂 Activity 的 ViewModel，模式切换与页面重建后恢复）
     */
    protected DownloadSearchViewModel.State searchState;
    /**
     * 下载源变化时重置页码并重新搜索（分类为统一静态表，随源切换无需刷新）
     */
    private final InvalidationListener sourceListener = observable -> {
        pageOffset.set(0);
        search();
    };

    public DownloadPage(Context context) {
        super(context, FCLPage.PAGE_ID_TEMP, R.layout.page_download);
        this.downloadProvider = DownloadProviders.getDownloadProvider();
        create();
    }

    public int getPageId() {
        return pageId;
    }

    /** 当前在途搜索任务；新创建的实例恒为 null，供回归测试区分"等待在途"与"重新发起搜索" */
    public TaskExecutor getExecutor() {
        return searchExecutors.get(pageId);
    }

    /**
     * 页面当前是否已就绪于指定模式（switchType 至少执行过一次且 pageId 一致）。
     * 收藏页等外部入口跳转详情前据此判断是否需要先 switchType：
     * 仅比较 pageId 会漏掉从未初始化的新实例（pageId 默认值恰为 MOD 模式），
     * 此时 repository/callback 为 null，详情页构造即失败
     */
    public boolean isTypeReady(int pageId) {
        return typeInitialized && this.pageId == pageId;
    }

    /**
     * 切换到指定下载模式：更新数据源、下载回调与特有控件，
     * 从 ViewModel 恢复该模式的搜索状态（有结果则不重新搜索）。
     */
    public void switchType(int pageId) {
        this.pageId = pageId;
        // 按模式获取搜索状态（各模式独立，避免恢复/写入到其他模式的状态）
        searchState = new ViewModelProvider(getActivity()).get(DownloadSearchViewModel.class).getState(pageId);

        // 数据源
        switch (pageId) {
            case PAGE_ID_DOWNLOAD_MODPACK:
                setupRepositories(ModrinthRemoteModRepository.MODPACKS, CurseForgeRemoteModRepository.MODPACKS, RemoteModRepository.Type.MODPACK);
                break;
            case PAGE_ID_DOWNLOAD_MOD:
                setupRepositories(ModrinthRemoteModRepository.MODS, CurseForgeRemoteModRepository.MODS, RemoteModRepository.Type.MOD);
                break;
            case PAGE_ID_DOWNLOAD_RESOURCE_PACK:
                setupRepositories(ModrinthRemoteModRepository.RESOURCE_PACKS, CurseForgeRemoteModRepository.RESOURCE_PACKS, RemoteModRepository.Type.MOD);
                break;
            case PAGE_ID_DOWNLOAD_SHADER_PACK:
                setupRepositories(ModrinthRemoteModRepository.SHADER_PACKS, CurseForgeRemoteModRepository.SHADER_PACKS, RemoteModRepository.Type.MOD);
                break;
            default:
                repository = CurseForgeRemoteModRepository.WORLDS;
                aggregateCurseRepository = null;
                aggregateModrinthRepository = null;
                break;
        }

        // 下载回调（按模式决定安装目录）：触发下载时动态取当前选中的游戏目录与版本，
        // 避免页面存活期间切换目录后仍下载到旧目录
        switch (pageId) {
            case PAGE_ID_DOWNLOAD_MODPACK:
                callback = file -> Versions.downloadModpackImpl(getContext(), Profiles.getSelectedProfile(), file);
                break;
            case PAGE_ID_DOWNLOAD_MOD:
                callback = file -> download(getContext(), file, "mods");
                break;
            case PAGE_ID_DOWNLOAD_RESOURCE_PACK:
                callback = file -> download(getContext(), file, "resourcepacks");
                break;
            case PAGE_ID_DOWNLOAD_SHADER_PACK:
                callback = file -> download(getContext(), file, "shaderpacks");
                break;
            default:
                callback = null;
                break;
        }

        // 下载源（世界模式固定 CurseForge，无 Modrinth）。
        // 恢复期间临时移除监听，避免 downloadSource 变化触发 refreshCategory 的重复搜索
        downloadSource.removeListener(sourceListener);
        boolean localized = pageId != PAGE_ID_DOWNLOAD_WORLD;
        if (localized) {
            downloadSources.get().setAll(getContext().getString(R.string.mods_aggregate), getContext().getString(R.string.mods_curseforge), getContext().getString(R.string.mods_modrinth));
            downloadSource.set(getContext().getString(R.string.mods_aggregate));
        } else {
            downloadSources.clear();
            downloadSource.set(getContext().getString(R.string.mods_curseforge));
        }
        if (searchState.source != null) {
            downloadSource.set(searchState.source);
        }
        initSourceSpinner();
        downloadSource.addListener(sourceListener);

        // 特有控件显隐
        boolean mod = pageId == PAGE_ID_DOWNLOAD_MOD;
        binding.modloader.setVisibility(mod ? View.VISIBLE : View.GONE);
        binding.modloaderText.setVisibility(mod ? View.VISIBLE : View.GONE);
        installModpack.setVisibility(pageId == PAGE_ID_DOWNLOAD_MODPACK ? View.VISIBLE : View.GONE);
        supportChinese.set(mod || pageId == PAGE_ID_DOWNLOAD_MODPACK);
        boolean chinese = LocaleUtils.isChinese(getContext());
        translate.setVisibility((mod || pageId == PAGE_ID_DOWNLOAD_MODPACK) && chinese ? View.VISIBLE : View.GONE);
        nameEditText.setHint(supportChinese.get() ? getContext().getString(R.string.search_hint_chinese) : getContext().getString(R.string.search_hint_english));
        if (mod) {
            binding.modloader.setSelection(searchState.modLoaderPosition);
            applyModLoader(searchState.modLoaderPosition);
        }

        // 恢复该模式的搜索条件（搜索框/游戏版本/排序；分类在分类列表就绪后恢复）
        nameEditText.setText(searchState.searchFilter);
        int versionIndex = Math.max(versionList.indexOf(searchState.userGameVersion), 0);
        gameVersionSpinner.setSelection(versionIndex);
        gameVersion.set(versionList.get(versionIndex));
        sortSpinner.setSelection(searchState.sortType.ordinal());
        sortType.set(searchState.sortType);

        // 刷新分类并恢复搜索状态（有结果直接恢复，不重新搜索）
        if (pageId == PAGE_ID_DOWNLOAD_WORLD) {
            refreshCategory(false);
        } else {
            // 本地化模式：分类走统一静态表（CurseForge/Modrinth id 成对），无需联网加载
            setupUnifiedCategories();
        }
        // 恢复搜索状态：失败恢复失败态、在途等回调、有结果直接恢复、否则重搜
        if (searchState.failed) {
            restoreResult();
        } else if (searchState.loading) {
            TaskExecutor running = searchExecutors.get(pageId);
            if (running != null && !running.isCancelled()) {
                // 搜索仍在进行且属于本页实例：显示进度，回调落地后自动渲染
                setLoading(true);
            } else {
                // 在途回调属于已销毁的旧页面实例，只会写回 ViewModel 字段而不会驱动本页，重新发起搜索
                search(searchState.userGameVersion, searchState.category, searchState.pageOffset, searchState.searchFilter, searchState.sortType);
            }
        } else if (searchState.result != null) {
            restoreResult();
        } else {
            search(searchState.userGameVersion, searchState.category, searchState.pageOffset, searchState.searchFilter, searchState.sortType);
        }
        typeInitialized = true;
    }

    /**
     * 本地化模式：按当前模式构建统一分类表并恢复上次选中的分类
     */
    private void setupUnifiedCategories() {
        categoryData.clear();
        categoryData.addAll(DownloadCategory.forPageId(pageId));
        ArrayList<String> labels = categoryData.stream().map(this::categoryLabel).collect(Collectors.toCollection(ArrayList::new));
        categorySpinner.setItems(labels);
        int index = 0;
        if (searchState.category instanceof DownloadCategory dc) {
            int i = categoryData.indexOf(dc);
            if (i >= 0) {
                index = i;
            }
        }
        categorySpinner.setSelection(index);
        category.set(categoryData.get(index));
    }

    /** 分类条目的显示文本 */
    private String categoryLabel(Object entry) {
        if (entry instanceof DownloadCategory dc) {
            if (dc.isAll()) {
                return getContext().getString(R.string.curse_category_0);
            }
            String localized = AndroidUtilKt.getLocalizedText(getContext(), dc.getKey());
            return localized.startsWith("curse_category_") || localized.startsWith("modrinth_category_") ? dc.getFallback() : localized;
        }
        return getLocalizedCategoryIndent((CategoryIndented) entry);
    }

    /**
     * 下载源 spinner 初始化/刷新（数据与显隐随模式变化）
     */
    private void initSourceSpinner() {
        sourceText.setVisibility(downloadSources.getSize() > 1 ? View.VISIBLE : View.GONE);
        sourceSpinner.setVisibility(downloadSources.getSize() > 1 ? View.VISIBLE : View.GONE);
        if (downloadSources.getSize() > 1) {
            sourceSpinner.setItems(new ArrayList<>(downloadSources));
            sourceSpinner.setSelection(sourceIndexOf(downloadSource.get()));
            sourceSpinner.setOnItemSelectedListener((index, item) -> downloadSource.set(item));
        }
    }

    /** 下载源在下拉项中的下标（聚合/CurseForge/Modrinth），未知值按聚合处理 */
    private int sourceIndexOf(String source) {
        if (getContext().getString(R.string.mods_curseforge).equals(source)) return 1;
        if (getContext().getString(R.string.mods_modrinth).equals(source)) return 2;
        return 0;
    }

    /**
     * 按模式构建仓库：跟随下载源的动态仓库 + 聚合搜索的两个固定源仓库
     */
    private void setupRepositories(RemoteModRepository modrinth, RemoteModRepository curse, RemoteModRepository.Type type) {
        repository = new LocalizedRepository(modrinth, curse, type, null);
        aggregateCurseRepository = new LocalizedRepository(modrinth, curse, type, getContext().getString(R.string.mods_curseforge));
        aggregateModrinthRepository = new LocalizedRepository(modrinth, curse, type, getContext().getString(R.string.mods_modrinth));
    }

    /**
     * 本地化仓库（Modrinth/CurseForge 双源，按模式指定仓库与类型）；
     * pinnedSource 非空时固定为该源（聚合搜索的两个分支各持有一个固定实例），为空时跟随页面选中的下载源
     */
    private class LocalizedRepository extends LocalizedRemoteModRepository {
        private final RemoteModRepository modrinthRepository;
        private final RemoteModRepository curseRepository;
        private final Type type;
        private final String pinnedSource;

        LocalizedRepository(RemoteModRepository modrinthRepository, RemoteModRepository curseRepository, Type type, String pinnedSource) {
            this.modrinthRepository = modrinthRepository;
            this.curseRepository = curseRepository;
            this.type = type;
            this.pinnedSource = pinnedSource;
        }

        private boolean useModrinth() {
            String modrinth = getContext().getString(R.string.mods_modrinth);
            return modrinth.equals(pinnedSource != null ? pinnedSource : downloadSource.get());
        }

        @Override
        protected RemoteModRepository getBackedRemoteModRepository() {
            if (useModrinth()) {
                return modrinthRepository;
            } else {
                return curseRepository;
            }
        }

        @Override
        protected SortType getBackedRemoteModRepositorySortOrder() {
            if (useModrinth()) {
                return SortType.NAME;
            } else {
                return SortType.POPULARITY;
            }
        }

        @Override
        public Type getType() {
            return type;
        }
    }

    /** 当前是否为聚合搜索（下载源选中聚合，仅本地化模式可选） */
    private boolean isAggregate() {
        return pageId != PAGE_ID_DOWNLOAD_WORLD && getContext().getString(R.string.mods_aggregate).equals(downloadSource.get());
    }

    /**
     * 条目对应的仓库：始终按条目自身来源路由。单源模式下搜索条目来源与所选下载源一致，
     * 返回当前仓库（行为不变）；收藏页跳转等外部入口传入的条目来源可能与当前下载源不同，
     * 此时路由到条目自身来源的仓库才正确
     */
    RemoteModRepository repositoryFor(RemoteMod mod) {
        boolean curse = mod.getData() instanceof CurseAddon;
        if (!isAggregate() && curse != isModrinthSourceSelected()) {
            return repository;
        }
        return curse ? aggregateCurseRepository : aggregateModrinthRepository;
    }

    /** 聚合模式下条目的来源标注（CurseForge/Modrinth 平台名），单源模式返回空串 */
    String getSourceLabel(RemoteMod mod) {
        if (!isAggregate()) return "";
        return getContext().getString(mod.getData() instanceof CurseAddon ? R.string.mods_curseforge : R.string.mods_modrinth);
    }

    /**
     * 本地文件反查远程版本：聚合模式同时反查 Modrinth 与 CurseForge 源并合并全部命中，
     * 同一 mod 双平台都有收录时两个平台的项目 id 都能命中列表"已安装"标记，
     * 不会因 Modrinth 命中短路而漏标 CurseForge 条目。
     * 单源失败只记日志不丢另一源结果；两源均无命中且存在异常时抛出首个异常。
     * 其余模式使用当前仓库（至多一个结果）
     */
    List<RemoteMod.Version> getRemoteVersionsByLocalFile(LocalModFile localModFile, Path file) throws IOException {
        if (isAggregate()) {
            List<RemoteMod.Version> result = new ArrayList<>(2);
            IOException firstFailure = null;
            try {
                aggregateModrinthRepository.getRemoteVersionByLocalFile(localModFile, file).ifPresent(result::add);
            } catch (IOException e) {
                firstFailure = e;
                Logging.LOG.log(Level.WARNING, "Failed to lookup local file on Modrinth " + file, e);
            }
            try {
                aggregateCurseRepository.getRemoteVersionByLocalFile(localModFile, file).ifPresent(result::add);
            } catch (IOException e) {
                if (firstFailure == null) firstFailure = e;
                Logging.LOG.log(Level.WARNING, "Failed to lookup local file on CurseForge " + file, e);
            }
            if (result.isEmpty() && firstFailure != null) {
                throw firstFailure;
            }
            return result;
        }
        return repository.getRemoteVersionByLocalFile(localModFile, file)
                .map(Collections::singletonList)
                .orElseGet(Collections::emptyList);
    }

    public void setLoading(boolean loading) {
        Schedulers.androidUIThread().execute(() -> {
            search.setEnabled(!loading);
            nameEditText.setEnabled(!loading);
            sourceSpinner.setEnabled(!loading);
            gameVersionSpinner.setEnabled(!loading);
            categorySpinner.setEnabled(!loading);
            sortSpinner.setEnabled(!loading);
            progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
            listLayout.setVisibility(loading ? View.GONE : View.VISIBLE);
            recyclerView.setVisibility(loading ? View.GONE : View.VISIBLE);
            if (loading) {
                retry.setVisibility(View.GONE);
            }
        });
    }

    public void setFailed() {
        Schedulers.androidUIThread().execute(() -> {
            retry.setVisibility(View.VISIBLE);
            progressBar.setVisibility(View.GONE);
            listLayout.setVisibility(View.GONE);
            recyclerView.setVisibility(View.GONE);
        });
    }

    public void search() {
        search(gameVersion.get(),
                category.get(),
                pageOffset.get(),
                Objects.requireNonNull(nameEditText.getText()).toString(),
                sortType.get());
    }

    public void search(String userGameVersion, Object category, int pageOffset, String searchFilter, RemoteModRepository.SortType sort) {
        retrySearch = null;
        setLoading(true);
        int searchPageId = pageId;
        // 回调落地前可能已 switchType 换模式（searchState 字段指向别的模式），过期路径的相位回写必须用发起时捕获的状态
        DownloadSearchViewModel.State startState = searchState;
        // 保存搜索条件与状态机相位，模式切换后据此恢复
        startState.userGameVersion = userGameVersion;
        startState.category = category;
        startState.pageOffset = pageOffset;
        startState.searchFilter = searchFilter;
        startState.sortType = sort;
        startState.source = downloadSource.get();
        startState.loading = true;
        startState.failed = false;
        int requestId = ++startState.searchRequestId;
        // 只取消本模式上一次请求，切换模式不打断其他模式的在途搜索
        TaskExecutor previous = searchExecutors.get(searchPageId);
        if (previous != null && !previous.isCancelled()) {
            previous.cancel();
        }
        // 以下参数取自发起时的快照，避免切模式后后台线程读到被改写的页面字段
        boolean aggregate = isAggregate();
        boolean modrinthSource = isModrinthSourceSelected();
        LocalizedRepository curseRepository = aggregateCurseRepository;
        LocalizedRepository modrinthRepository = aggregateModrinthRepository;
        RemoteModRepository singleSourceRepository = searchPageId == PAGE_ID_DOWNLOAD_WORLD
                ? repository
                : modrinthSource ? modrinthRepository : curseRepository;
        RemoteModRepository.Category singleSourceCategory = toSingleSourceCategory(category, modrinthSource);
        ModLoaderType modLoader = searchPageId == PAGE_ID_DOWNLOAD_MOD ? selectedModLoader : null;

        TaskExecutor taskExecutor = Task.supplyAsync(() -> {
                    SearchOutcome outcome;
                    if (aggregate) {
                        outcome = searchAggregated(curseRepository, modrinthRepository, userGameVersion, category instanceof DownloadCategory dc ? dc : null, pageOffset, searchFilter, sort);
                    } else {
                        RemoteModRepository.SearchResult result = singleSourceRepository.search(downloadProvider, userGameVersion, singleSourceCategory, pageOffset, SEARCH_PAGE_SIZE, searchFilter, sort, RemoteModRepository.SortOrder.DESC);
                        outcome = new SearchOutcome((ArrayList<RemoteMod>) result.getResults().collect(Collectors.toList()), result.getTotalPages(), null);
                    }
                    ArrayList<RemoteMod> list = outcome.mods();
                    if (modLoader != null) {
                        list = (ArrayList<RemoteMod>) list.parallelStream().filter(mod -> {
                            try {
                                RemoteModRepository modRepository = mod.getData() instanceof CurseAddon ? curseRepository : modrinthRepository;
                                return mod.getData().loadVersions(modRepository).flatMap(v -> v.loaders().stream()).collect(Collectors.toCollection(ArrayList::new)).contains(modLoader);
                            } catch (Throwable ignore) {
                            }
                            return true;
                        }).collect(Collectors.toList());
                    }
                    return outcome.withMods(list);
                })
                .whenComplete(Schedulers.androidUIThread(), (outcome, exception) -> {
                    // 已发起更新的搜索（或重建页面后重新搜索）：过期回调既不能写回状态，也不能改当前界面
                    if (startState.searchRequestId != requestId) {
                        return;
                    }
                    searchExecutors.remove(searchPageId);
                    startState.loading = false;
                    if (exception instanceof CancellationException) {
                        return;
                    }
                    boolean active = searchPageId == pageId;
                    // 宿主 Activity 已销毁（切换缩放/语言重建后在途回调落地）：旧页面视图不可再驱动，
                    // 仅保存结果供重建后的页面恢复
                    if (getActivity().isDestroyed() || getActivity().isFinishing()) {
                        if (exception == null) {
                            startState.failed = false;
                            startState.result = outcome.mods();
                            startState.pageCount = outcome.totalPages();
                        } else {
                            startState.failed = true;
                            startState.result = null;
                            startState.pageCount = -1;
                        }
                        startState.adapter = null;
                        return;
                    }
                    if (exception == null) {
                        // 无论当前是否停留在该模式都保存结果，切回时直接恢复显示
                        startState.failed = false;
                        startState.result = outcome.mods();
                        startState.pageCount = outcome.totalPages();
                        startState.adapter = null;
                        if (!active) {
                            return;
                        }
                        setLoading(false);
                        this.pageOffset.set(startState.pageOffset);
                        pageCount.set(outcome.totalPages());
                        adapter = createAdapter(outcome.mods());
                        startState.adapter = adapter;
                        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
                        recyclerView.setAdapter(adapter);
                        if (outcome.partialWarning() != null) {
                            Toast.makeText(getContext(), outcome.partialWarning(), Toast.LENGTH_LONG).show();
                        }
                    } else {
                        startState.failed = true;
                        startState.result = null;
                        startState.pageCount = -1;
                        startState.adapter = null;
                        if (!active) {
                            return;
                        }
                        setLoading(false);
                        setFailed();
                        this.pageOffset.set(startState.pageOffset);
                        pageCount.set(-1);
                        retrySearch = () -> search(userGameVersion, category, pageOffset, searchFilter, sort);
                    }
                }).executor(true);
        searchExecutors.put(searchPageId, taskExecutor);
    }

    /**
     * 聚合搜索：两源并行检索后交错合并（同一序号 CurseForge 在前），并做跨平台保守合并
     * （归一化 slug/标题一致且两平台更新时间接近才隐藏其一，否则两个源的版本都显示）；
     * 分类筛选按各源自身的 id 过滤（仅一侧有该分类时只检索该侧）；
     * 单源失败不阻断另一源（降级为单源结果并提示），双源均失败时抛出异常。
     * 参考 ResourceSearcher（https://github.com/Meloong-Git/PCL/blob/main/Plain%20Craft%20Launcher%202/Modules/Resource/ResourceSearcher.vb）
     */
    private SearchOutcome searchAggregated(LocalizedRepository curseRepository, LocalizedRepository modrinthRepository, String userGameVersion, @Nullable DownloadCategory category, int pageOffset, String searchFilter, RemoteModRepository.SortType sort) throws IOException {
        // 「全部」或未选分类时两源都搜；单侧分类只搜拥有它的源
        CompletableFuture<RemoteModRepository.SearchResult> curseFuture = category == null || category.isAll() || category.getCfId() != null
                ? CompletableFuture.supplyAsync(
                        () -> searchUnchecked(curseRepository, downloadProvider, userGameVersion, toCurseCategory(category), pageOffset, searchFilter, sort),
                        Schedulers.io())
                : null;
        CompletableFuture<RemoteModRepository.SearchResult> modrinthFuture = category == null || category.isAll() || category.getMrId() != null
                ? CompletableFuture.supplyAsync(
                        () -> searchUnchecked(modrinthRepository, downloadProvider, userGameVersion, toModrinthCategory(category), pageOffset, searchFilter, sort),
                        Schedulers.io())
                : null;

        RemoteModRepository.SearchResult curseResult = null;
        RemoteModRepository.SearchResult modrinthResult = null;
        IOException curseError = null;
        IOException modrinthError = null;
        if (curseFuture != null) {
            try {
                curseResult = joinSearch(curseFuture);
            } catch (IOException e) {
                curseError = e;
                Logging.LOG.log(Level.WARNING, "聚合搜索 CurseForge 源失败", e);
            }
        }
        if (modrinthFuture != null) {
            try {
                modrinthResult = joinSearch(modrinthFuture);
            } catch (IOException e) {
                modrinthError = e;
                Logging.LOG.log(Level.WARNING, "聚合搜索 Modrinth 源失败", e);
            }
        }
        if (curseResult == null && modrinthResult == null) {
            if (curseError != null) {
                throw curseError;
            }
            if (modrinthError != null) {
                throw modrinthError;
            }
            throw new IOException("Aggregated search returned no result");
        }

        List<RemoteMod> curseMods = curseResult == null ? List.of() : curseResult.getResults().collect(Collectors.toList());
        List<RemoteMod> modrinthMods = modrinthResult == null ? List.of() : modrinthResult.getResults().collect(Collectors.toList());
        ArrayList<RemoteMod> merged = new ArrayList<>(curseMods.size() + modrinthMods.size());
        Map<String, Instant> seenKeys = new HashMap<>();
        for (int i = 0; i < Math.max(curseMods.size(), modrinthMods.size()); i++) {
            if (i < curseMods.size()) addIfDistinct(merged, seenKeys, curseMods.get(i));
            if (i < modrinthMods.size()) addIfDistinct(merged, seenKeys, modrinthMods.get(i));
        }

        int totalPages = Math.max(curseResult == null ? 0 : curseResult.getTotalPages(), modrinthResult == null ? 0 : modrinthResult.getTotalPages());
        String warning = null;
        if (curseError != null) {
            warning = getContext().getString(R.string.search_aggregate_partial, getContext().getString(R.string.mods_curseforge), getContext().getString(R.string.mods_modrinth));
        } else if (modrinthError != null) {
            warning = getContext().getString(R.string.search_aggregate_partial, getContext().getString(R.string.mods_modrinth), getContext().getString(R.string.mods_curseforge));
        }
        return new SearchOutcome(merged, totalPages, warning);
    }

    /** 单源检索的分类参数：世界模式为原生分类直传，本地化模式按当前下载源取统一条目的对应平台 id */
    private static RemoteModRepository.Category toSingleSourceCategory(Object entry, boolean modrinth) {
        if (entry instanceof RemoteModRepository.Category nativeCategory) {
            return nativeCategory;
        }
        return modrinth ? toModrinthCategory(entry) : toCurseCategory(entry);
    }

    /** 统一分类条目转 CurseForge 检索分类（无对应分类返回 null；检索时读取 self 的 id） */
    private static RemoteModRepository.Category toCurseCategory(Object entry) {
        if (!(entry instanceof DownloadCategory dc) || dc.getCfId() == null) {
            return null;
        }
        CurseAddon.Category self = new CurseAddon.Category(dc.getCfId(), 432, dc.getFallback(), "", "", "", Instant.EPOCH, false, 0, 0);
        return new RemoteModRepository.Category(self, String.valueOf(dc.getCfId()), List.of());
    }

    /** 统一分类条目转 Modrinth 检索分类（无对应分类返回 null；检索时仅读取 id） */
    private static RemoteModRepository.Category toModrinthCategory(Object entry) {
        if (!(entry instanceof DownloadCategory dc) || dc.getMrId() == null) {
            return null;
        }
        return new RemoteModRepository.Category(null, dc.getMrId(), List.of());
    }

    /** 当前是否选中 Modrinth 单源 */
    private boolean isModrinthSourceSelected() {
        return pageId != PAGE_ID_DOWNLOAD_WORLD && getContext().getString(R.string.mods_modrinth).equals(downloadSource.get());
    }

    /** 在异步线程执行单源搜索：Supplier 不允许受检异常，IOException 包装为 UncheckedIOException 传递 */
    private static RemoteModRepository.SearchResult searchUnchecked(RemoteModRepository repository, DownloadProvider downloadProvider, String gameVersion, RemoteModRepository.Category category, int pageOffset, String searchFilter, RemoteModRepository.SortType sort) {
        try {
            return repository.search(downloadProvider, gameVersion, category, pageOffset, SEARCH_PAGE_SIZE, searchFilter, sort, RemoteModRepository.SortOrder.DESC);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 取异步搜索结果，统一包装为 IOException */
    private static RemoteModRepository.SearchResult joinSearch(CompletableFuture<RemoteModRepository.SearchResult> future) throws IOException {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof UncheckedIOException unchecked && unchecked.getCause() != null) {
                cause = unchecked.getCause();
            }
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException(cause);
        }
    }

    /** 条目唯一键：仅保留字母数字并转小写（空串返回 null，表示不参与去重） */
    private static String normalizeKey(String value) {
        if (value == null) return null;
        StringBuilder result = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            if (Character.isLetterOrDigit(c)) result.append(Character.toLowerCase(c));
        }
        String normalized = result.toString();
        return normalized.isEmpty() ? null : normalized;
    }

    /** 跨平台重复条目的合并窗口：最近更新时间相差不超过该天数才视为同一工程的同步数据（PCL 的保守合并策略） */
    private static final long MERGE_WINDOW_DAYS = 7;

    /** 条目的最近更新时间（用于跨平台合并的同步性确认；数据不可得返回 null） */
    private static Instant lastModified(RemoteMod mod) {
        Object data = mod.getData();
        if (data instanceof CurseAddon addon) {
            return addon.dateModified();
        }
        if (data instanceof ModrinthRemoteModRepository.Project project) {
            return project.updated();
        }
        return null;
    }

    /**
     * 跨平台合并判定：归一化后的 slug 或标题一致，且两平台最近更新时间相差不超过
     * {@link #MERGE_WINDOW_DAYS} 天（同一工程的同步数据）才隐藏其一（保留先出现的条目）；
     * 数据不同步或时间不可得时两个平台的条目都显示，由用户自行选择前置/依赖更完整的源。
     */
    private static void addIfDistinct(ArrayList<RemoteMod> merged, Map<String, Instant> seenKeys, RemoteMod mod) {
        String slugKey = normalizeKey(mod.getSlug());
        String titleKey = normalizeKey(mod.getTitle());
        String hit = null;
        if (slugKey != null && seenKeys.containsKey("slug:" + slugKey)) {
            hit = "slug:" + slugKey;
        } else if (titleKey != null && seenKeys.containsKey("title:" + titleKey)) {
            hit = "title:" + titleKey;
        }
        if (hit != null) {
            Instant existing = seenKeys.get(hit);
            Instant modified = lastModified(mod);
            if (existing == null || modified == null
                    || Math.abs(Duration.between(existing, modified).toDays()) > MERGE_WINDOW_DAYS) {
                merged.add(mod);
            }
            return;
        }
        Instant modified = lastModified(mod);
        if (slugKey != null) {
            seenKeys.put("slug:" + slugKey, modified);
        }
        if (titleKey != null) {
            seenKeys.put("title:" + titleKey, modified);
        }
        merged.add(mod);
    }

    private RemoteModListAdapter createAdapter(ArrayList<RemoteMod> list) {
        return new RemoteModListAdapter(getContext(), this, list, mod -> {
            RemoteModInfoPage page = new RemoteModInfoPage(getContext(), FCLPage.PAGE_ID_TEMP, this, mod, callback);
            UIManager.getInstance().getDownloadUI().showTempPage(page);
        });
    }

    /**
     * 恢复该模式上次的搜索结果（切换回时调用），不重新搜索；
     * 复用该模式缓存的 adapter 时不重建列表，避免 item 滑入动画重播
     */
    private void restoreResult() {
        if (searchState.failed) {
            // 恢复失败态：显示重试入口而不自动重搜（重试沿用上次搜索条件）
            setLoading(false);
            setFailed();
            retrySearch = () -> search(searchState.userGameVersion, searchState.category, searchState.pageOffset, searchState.searchFilter, searchState.sortType);
            return;
        }
        setLoading(false);
        retry.setVisibility(View.GONE);
        pageOffset.set(searchState.pageOffset);
        pageCount.set(searchState.pageCount);
        adapter = searchState.adapter;
        if (adapter == null) {
            adapter = createAdapter(searchState.result);
            searchState.adapter = adapter;
        }
        // DownloadUI 被 ViewPager2 回收重建后 RecyclerView 是全新视图（无 LayoutManager），
        // 复用缓存的 adapter 时也要补上，否则列表不会渲染
        if (recyclerView.getLayoutManager() == null) {
            recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        }
        recyclerView.setAdapter(adapter);
        // 复用缓存 adapter 时本地安装状态可能已变化，重新检测
        refreshInstalledState();
    }

    protected String getLocalizedCategoryIndent(CategoryIndented indented) {
        if (indented.category() == null) {
            return getContext().getString(R.string.curse_category_0);
        }
        StringBuilder result = new StringBuilder();
        result.append(StringUtils.repeats(' ', indented.indent() * 4));

        Object self = indented.category().self();
        boolean modrinth = self instanceof ModrinthRemoteModRepository.Category;
        String localized = getLocalizedCategory(indented.category().id(), modrinth);
        if (localized.startsWith("curse_category_") || localized.startsWith("modrinth_category_")) {
            // 未命中本地化，回退到平台原始名
            if (self instanceof CurseAddon.Category curseCategory) {
                result.append(curseCategory.name());
            } else if (self instanceof ModrinthRemoteModRepository.Category modrinthCategory) {
                result.append(modrinthCategory.name());
            }
        } else {
            result.append(localized);
        }
        return result.toString();
    }

    public void create() {
        binding = PageDownloadBinding.bind(getContentView());
        searchState = new ViewModelProvider(getActivity()).get(DownloadSearchViewModel.class).getState(getPageId());
        searchLayout = findViewById(R.id.search_layout);
        ThemeEngine.getInstance().registerEvent(searchLayout, () -> searchLayout.setBackgroundTintList(new ColorStateList(new int[][]{{}}, new int[]{ThemeEngine.getInstance().getTheme().getLtColor()})));

        search = findViewById(R.id.search);
        search.setOnClickListener(this);
        installModpack = findViewById(R.id.install_modpack);
        installModpack.setOnClickListener(this);
        translate = findViewById(R.id.translate);
        translate.setOnClickListener(this);

        nameEditText = findViewById(R.id.name);
        sourceText = findViewById(R.id.download_source_text);
        sourceSpinner = findViewById(R.id.download_source);
        gameVersionSpinner = findViewById(R.id.game_version);
        categorySpinner = findViewById(R.id.category);
        sortSpinner = findViewById(R.id.sort);

        listLayout = findViewById(R.id.list_layout);
        page = findViewById(R.id.page);
        next = findViewById(R.id.next);
        previous = findViewById(R.id.previous);
        first = findViewById(R.id.first);
        last = findViewById(R.id.last);
        recyclerView = findViewById(R.id.list);
        progressBar = findViewById(R.id.progress);
        retry = findViewById(R.id.retry);
        next.setOnClickListener(this);
        previous.setOnClickListener(this);
        first.setOnClickListener(this);
        last.setOnClickListener(this);
        retry.setOnClickListener(this);
        page.setOnClickListener(this);

        nameEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                search();
                return true;
            }
            return false;
        });
        nameEditText.setHint(supportChinese.get() ? getContext().getString(R.string.search_hint_chinese) : getContext().getString(R.string.search_hint_english));

        versionList.addAll(Arrays.stream(RemoteModRepository.DEFAULT_GAME_VERSIONS).collect(Collectors.toList()));
        versionList.add(0, "");
        gameVersionSpinner.setItems(versionList);
        gameVersionSpinner.setSelection(0);
        gameVersionSpinner.setOnItemSelectedListener((index, item) -> gameVersion.set(item));

        // 占位分类（switchType 时按模式重建：本地化模式为统一静态表，世界模式为动态 CF 分类树）
        categoryData.add(DownloadCategory.ALL);
        ArrayList<String> categoryStringList = categoryData.stream().map(this::categoryLabel).collect(Collectors.toCollection(ArrayList::new));
        categorySpinner.setItems(categoryStringList);
        categorySpinner.setSelection(0);
        category.set(categoryData.get(0));
        categorySpinner.setOnItemSelectedListener((index, item) -> category.set(categoryData.get(index)));
        downloadSource.addListener(sourceListener);

        ArrayList<String> sorts = new ArrayList<>();
        sorts.add(getContext().getString(R.string.curse_sort_popularity));
        sorts.add(getContext().getString(R.string.curse_sort_name));
        sorts.add(getContext().getString(R.string.curse_sort_date_created));
        sorts.add(getContext().getString(R.string.curse_sort_last_updated));
        sorts.add(getContext().getString(R.string.curse_sort_author));
        sorts.add(getContext().getString(R.string.curse_sort_total_downloads));
        // 条目为本地化文本，按下标映射到 SortType（顺序与枚举 values() 一致）
        sortSpinner.setItems(sorts);
        sortSpinner.setSelection(0);
        sortSpinner.setOnItemSelectedListener((index, item) -> sortType.set(RemoteModRepository.SortType.values()[index]));
        pageOffset.addListener(observable -> getActivity().runOnUiThread(() -> page.setText(getContext().getString(R.string.search_page_n, pageOffset.get() + 1, pageCount.get() == -1 ? "-" : pageCount.getValue().toString()))));
        pageCount.addListener(observable -> getActivity().runOnUiThread(() -> page.setText(getContext().getString(R.string.search_page_n, pageOffset.get() + 1, pageCount.get() == -1 ? "-" : pageCount.getValue().toString()))));

        // Mod 模式特有的加载器筛选
        List<String> modLoaderList = new ArrayList<>();
        modLoaderList.add(getContext().getString(R.string.curse_category_0));
        modLoaderList.add("Forge");
        modLoaderList.add("NeoForge");
        modLoaderList.add("Fabric");
        modLoaderList.add("Quilt");
        binding.modloader.setItems(modLoaderList);
        binding.modloader.setOnItemSelectedListener((index, item) -> applyModLoader(index));
    }

    /**
     * 应用加载器筛选（记录搜索状态并映射枚举；模式恢复时也会调用以同步选中值）
     */
    private void applyModLoader(int position) {
        searchState.modLoaderPosition = position;
        switch (position) {
            case 1:
                selectedModLoader = ModLoaderType.FORGE;
                break;
            case 2:
                selectedModLoader = ModLoaderType.NEO_FORGED;
                break;
            case 3:
                selectedModLoader = ModLoaderType.FABRIC;
                break;
            case 4:
                selectedModLoader = ModLoaderType.QUILT;
                break;
            default:
                selectedModLoader = null;
                break;
        }
    }

    /**
     * 下载到当前选中游戏目录的指定子目录（版本未选中时落到根目录）
     */
    private void download(Context context, RemoteMod.Version file, String subdirectoryName) {
        Profile profile = Profiles.getSelectedProfile();
        String version = profile.getSelectedVersion();

        Path runDirectory = version != null && profile.getRepository().hasVersion(version) ? profile.getRepository().getRunDirectory(version).toPath() : profile.getRepository().getBaseDirectory().toPath();
        Path modsDirectory = runDirectory.resolve(subdirectoryName);
        ModManager modManager = version == null ? null : profile.getRepository().getModManager(version);

        DownloadAddonDialog dialog = new DownloadAddonDialog(context, file.file().filename(), name -> {
            Path dest = modsDirectory.resolve(name);

            FileDownloadTask fileTask = new FileDownloadTask(NetworkUtils.toURL(file.file().url()), dest.toFile());
            fileTask.setName(file.name());
            Task<Void> downloadTask = Task.composeAsync(() -> fileTask);
            TaskExecutor executor = downloadTask.whenComplete(Schedulers.androidUIThread(), exception -> {
                    if (exception != null) {
                        if (exception instanceof CancellationException) {
                            Toast.makeText(context, context.getString(R.string.message_cancelled), Toast.LENGTH_SHORT).show();
                        } else {
                            FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(context);
                            builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                            builder.setCancelable(false);
                            builder.setTitle(context.getString(R.string.install_failed_downloading));
                            builder.setMessage(DownloadProviders.localizeErrorMessage(context, exception));
                            builder.setNegativeButton(context.getString(com.tungsten.fcl.R.string.dialog_positive), null);
                            builder.create().show();
                        }
                    } else {
                        Toast.makeText(context, context.getString(R.string.install_success), Toast.LENGTH_SHORT).show();
                        refreshInstalledState();
                        notifyModsChanged(modManager, modsDirectory, dest);
                    }
                }).executor();
                DownloadManager.submit(name, fileTask, executor);
                executor.start();
        });
        dialog.show();
    }

    /** 目标实例的模组加载器集合；版本未知或解析失败时返回空集合。 */
    private static Set<ModLoaderType> targetLoaders(Profile profile, @Nullable String version) {
        try {
            if (version == null || !profile.getRepository().hasVersion(version))
                return Collections.emptySet();
            return LibraryAnalyzer.analyze(
                    profile.getRepository().getResolvedPreservingPatchesVersion(version), version)
                    .getModLoaders();
        } catch (RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "Failed to analyze mod loaders of version " + version, e);
            return Collections.emptySet();
        }
    }

    /**
     * 带上前置下载：后台解析必需前置闭包与可选前置，解析完成后由用户在对话框中选择；
     * 确认后本体、必需前置与所选项及随附必需前置一起入队，取消或关闭不下载。
     * 不弹命名对话框，直接使用原始文件名；本地已安装的模组通过当前下载源的反查接口跳过。
     */
    public void downloadWithDependencies(Context context, Profile profile, @Nullable String version, RemoteMod.Version file, String subdirectoryName) {
        if (version == null) version = profile.getSelectedVersion();
        Path runDirectory = profile.getRepository().hasVersion(version) ? profile.getRepository().getRunDirectory(version).toPath() : profile.getRepository().getBaseDirectory().toPath();
        Path modsDirectory = runDirectory.resolve(subdirectoryName);
        ModManager modManager = profile.getRepository().getModManager(version);

        // 本体已安装时跳过本体，前置仍会安装
        String targetVersion = version;
        DependencySelectionDialog dialog = new DependencySelectionDialog(context);
        TaskExecutor executor = Task.supplyAsync(() -> ModDependenciesResolver.resolveSelectable(file, modsDirectory,
                        file.self().getType().getRemoteModRepository(), targetLoaders(profile, targetVersion)))
                .whenComplete(Schedulers.androidUIThread(), (result, exception) -> {
                    if (exception instanceof CancellationException)
                        return;
                    if (!dialog.isShowing())
                        return;
                    if (exception != null || result == null) {
                        dialog.dismiss();
                        Toast.makeText(context, context.getString(R.string.mods_dependency_resolve_failed), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (result.requiredDependencies().isEmpty() && result.optionalDependencies().isEmpty()) {
                        dialog.dismiss();
                        submitResolvedDependencies(context, file, result, List.of(), modsDirectory, modManager);
                    } else {
                        dialog.showResult(result, selected ->
                                submitResolvedDependencies(context, file, result, selected, modsDirectory, modManager));
                    }
                }).executor();
        dialog.setOnDismissListener(d -> executor.cancel());
        dialog.showParsing();
        dialog.show();
        executor.start();
    }

    /** 提交已解析的模组下载：本体（未安装时）、必需前置与所选可选前置及其随附必需前置，按文件名去重 */
    private void submitResolvedDependencies(Context context, RemoteMod.Version root,
                                            ModDependenciesResolver.SelectableResult result,
                                            List<ModDependenciesResolver.OptionalDependency> selectedOptional,
                                            Path modsDirectory, ModManager modManager) {
        List<RemoteMod.Version> toSubmit = new ArrayList<>();
        Set<String> queued = new HashSet<>();
        if (!result.rootInstalled() && queued.add(root.file().filename())) {
            toSubmit.add(root);
        }
        for (ModDependenciesResolver.ResolvedDependency dependency : result.requiredDependencies()) {
            if (queued.add(dependency.version().file().filename())) {
                toSubmit.add(dependency.version());
            }
        }
        for (ModDependenciesResolver.OptionalDependency optional : selectedOptional) {
            RemoteMod.Version version = optional.dependency().version();
            if (queued.add(version.file().filename())) {
                toSubmit.add(version);
            }
            for (ModDependenciesResolver.ResolvedDependency dependency : optional.requiredDependencies()) {
                if (queued.add(dependency.version().file().filename())) {
                    toSubmit.add(dependency.version());
                }
            }
        }
        for (RemoteMod.Version version : toSubmit) {
            submitModDownload(context, version.file().filename(), version, modsDirectory, modManager);
        }
        if (result.rootInstalled()) {
            Toast.makeText(context, context.getString(R.string.mods_already_installed), Toast.LENGTH_SHORT).show();
        }
        if (result.installedSkipped() > 0) {
            Toast.makeText(context, context.getString(R.string.mods_installed_skipped_note, result.installedSkipped()), Toast.LENGTH_SHORT).show();
        }
        if (!result.failedTitles().isEmpty()) {
            Toast.makeText(context, context.getString(R.string.mods_dependency_skipped_note, result.failedTitles().size()), Toast.LENGTH_SHORT).show();
        }
    }

    /** 提交单个模组文件到下载队列：队列标题与保存文件均使用原始文件名；成功完成后刷新安装状态 */
    private void submitModDownload(Context context, String filename, RemoteMod.Version version, Path modsDirectory, ModManager modManager) {
        Path dest = modsDirectory.resolve(filename);
        FileDownloadTask fileTask = new FileDownloadTask(NetworkUtils.toURL(version.file().url()), dest.toFile(), version.file().getIntegrityCheck());
        fileTask.setName(filename);
        Task<Void> downloadTask = Task.composeAsync(() -> fileTask);
        TaskExecutor executor = downloadTask.whenComplete(Schedulers.androidUIThread(), exception -> {
            if (exception != null && !(exception instanceof CancellationException)) {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(context);
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                builder.setCancelable(false);
                builder.setTitle(context.getString(R.string.install_failed_downloading));
                builder.setMessage(DownloadProviders.localizeErrorMessage(context, exception));
                builder.setNegativeButton(context.getString(com.tungsten.fcl.R.string.dialog_positive), null);
                builder.create().show();
            } else if (exception == null) {
                refreshInstalledState();
                notifyModsChanged(modManager, modsDirectory, dest);
            }
        }).executor();
        DownloadManager.submit(filename, fileTask, executor);
        executor.start();
    }

    /**
     * 模组文件落地后：同步进 ModManager 缓存并登记目录快照（避免下次 getMods 因快照失配
     * 触发全量重扫），同时经 ModsChanged tick 流驱动模组管理页自动重载；
     * 下载目录不是该版本的 mods 目录（如资源包目录）时跳过
     */
    private void notifyModsChanged(@Nullable ModManager modManager, Path modsDirectory, Path dest) {
        if (modManager == null || !modsDirectory.equals(modManager.getModsDirectory())) return;
        Schedulers.io().execute(() -> {
            try {
                modManager.registerModFile(dest);
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Failed to sync downloaded mod file " + dest, e);
            }
        });
        // 逐文件通知（一键含前置/收藏批量共用 submitModDownload 入口），300ms debounce 收敛
        ModsChanged.notifyChanged();
    }

    /** 批量下载计划：去重后待入队的文件、因已安装跳过的模组数、解析失败的模组名 */
    public record BatchDownloadPlan(List<RemoteMod.Version> toSubmit, int installedSkipped, List<String> failedTitles) {}

    /** 批量下载入队完成回调（UI 线程）：queuedCount 为实际入队文件数 */
    public interface BatchDownloadCallback {
        void onQueued(int queuedCount, int installedSkipped, int failedCount);
    }

    /**
     * 批量一键下载：逐个解析 REQUIRED 前置闭包，全部文件按文件名去重后统一入队；
     * 已安装的本体/前置跳过；完成后在 UI 线程回调入队统计。
     * 解析阶段本身作为下载面板条目展示（带逐模组进度），解析完成后条目移除、下载任务入列
     */
    public void downloadModsBatch(Context context, Profile profile, @Nullable String version, List<RemoteMod.Version> files, String subdirectoryName, @Nullable BatchDownloadCallback callback) {
        if (version == null) version = profile.getSelectedVersion();
        Path runDirectory = profile.getRepository().hasVersion(version) ? profile.getRepository().getRunDirectory(version).toPath() : profile.getRepository().getBaseDirectory().toPath();
        Path modsDirectory = runDirectory.resolve(subdirectoryName);
        ModManager modManager = profile.getRepository().getModManager(version);
        String targetVersion = version;
        Task<BatchDownloadPlan> resolveTask = new Task<BatchDownloadPlan>() {
            @Override
            public void execute() throws Exception {
                Set<ModLoaderType> targetLoaders = targetLoaders(profile, targetVersion);
                List<RemoteMod.Version> toSubmit = new ArrayList<>();
                Set<String> queued = new HashSet<>();
                int installedSkipped = 0;
                List<String> failedTitles = new ArrayList<>();
                updateProgress(0, files.size());
                for (int index = 0; index < files.size(); index++) {
                    RemoteMod.Version file = files.get(index);
                    try {
                        ModDependenciesResolver.Result result = ModDependenciesResolver.resolve(file, modsDirectory, file.self().getType().getRemoteModRepository(), targetLoaders);
                        if (!result.rootInstalled() && queued.add(file.file().filename())) {
                            toSubmit.add(file);
                        } else if (result.rootInstalled()) {
                            installedSkipped++;
                        }
                        for (ModDependenciesResolver.ResolvedDependency dep : result.dependencies()) {
                            if (queued.add(dep.version().file().filename())) {
                                toSubmit.add(dep.version());
                            }
                        }
                        failedTitles.addAll(result.failedTitles());
                    } catch (Exception e) {
                        failedTitles.add(file.name());
                    }
                    updateProgress(index + 1, files.size());
                }
                setResult(new BatchDownloadPlan(toSubmit, installedSkipped, failedTitles));
            }
        };
        TaskExecutor executor = resolveTask.whenComplete(Schedulers.androidUIThread(), (plan, exception) -> {
            if (exception != null || plan == null) {
                if (callback != null) callback.onQueued(0, 0, files.size());
                return;
            }
            for (RemoteMod.Version file : plan.toSubmit()) {
                submitModDownload(context, file.file().filename(), file, modsDirectory, modManager);
            }
            if (callback != null) callback.onQueued(plan.toSubmit().size(), plan.installedSkipped(), plan.failedTitles().size());
        }).executor();
        DownloadManager.submit(context.getString(R.string.mods_batch_resolving), resolveTask, executor);
        executor.start();
    }

    /**
     * 本地已安装模组变化后刷新列表"已安装"标记（adapter 内部有变化检测，重复调用无害）
     */
    private void refreshInstalledState() {
        if (adapter != null) {
            adapter.refreshInstalledState();
        }
    }


    @Override
    public void onClick(View v) {
        if (v == search) {
            pageOffset.set(0);
            search();
        }
        if (v == installModpack) {
            Versions.importModpack(getContext());
        }
        if (v == translate) {
            showTranslationDialog();
        }
        if (v == next && pageCount.get() > 1 && pageOffset.get() < pageCount.get() - 1) {
            pageOffset.set(pageOffset.get() + 1);
            search();
        }
        if (v == previous && pageOffset.get() > 0) {
            pageOffset.set(pageOffset.get() - 1);
            search();
        }
        if (v == first && pageCount.get() != 0 && pageCount.get() != -1) {
            pageOffset.set(0);
            search();
        }
        if (v == last && pageCount.get() != 0 && pageCount.get() != -1) {
            pageOffset.set(pageCount.get() - 1);
            search();
        }
        if (v == retry && retrySearch != null) {
            retrySearch.run();
        }
        if (v == page && pageCount.get() != 0 && pageCount.get() != -1) {
            new EditDialog(getContext(), s -> {
                try {
                    int i = Integer.parseInt(s);
                    if (i <= 0) {
                        i = 1;
                    } else if (i > pageCount.get()) {
                        i = pageCount.get();
                    }
                    pageOffset.set(i - 1);
                    search();
                } catch (Throwable ignore) {
                }
            }).show();
        }
    }

    public RemoteModRepository getRepository() {
        return repository;
    }

    private record CategoryIndented(int indent, RemoteModRepository.Category category) {
    }

    /** 一次搜索的产物：结果条目、总页数与可选的部分失败提示（聚合模式单源失败时非空） */
    private record SearchOutcome(ArrayList<RemoteMod> mods, int totalPages, String partialWarning) {
        SearchOutcome withMods(ArrayList<RemoteMod> mods) {
            return new SearchOutcome(mods, totalPages, partialWarning);
        }
    }

    private static void resolveCategory(RemoteModRepository.Category category, int indent, List<CategoryIndented> result) {
        result.add(new CategoryIndented(indent, category));
        for (RemoteModRepository.Category subcategory : category.subcategories()) {
            resolveCategory(subcategory, indent + 1, result);
        }
    }

    /**
     * 世界模式：异步加载 CurseForge 分类树并恢复选中（世界无 Modrinth 源，不参与统一分类表）
     */
    private void refreshCategory(boolean search) {
        int refreshPageId = pageId;
        Task.supplyAsync(() -> repository.getCategories())
                .thenAcceptAsync(Schedulers.androidUIThread(), categories -> {
                    // 模式已切换时跳过过期回调，避免旧模式分类覆盖当前页面
                    if (refreshPageId != pageId) {
                        return;
                    }
                    ArrayList<CategoryIndented> result = new ArrayList<>();
                    result.add(new CategoryIndented(0, null));
                    for (RemoteModRepository.Category category : Lang.toIterable(categories)) {
                        resolveCategory(category, 0, result);
                    }
            categoryData.clear();
            categoryData.addAll(result);
            ArrayList<String> resultStr = result.stream().map(this::getLocalizedCategoryIndent).collect(Collectors.toCollection(ArrayList::new));
            categorySpinner.setItems(resultStr);
            categorySpinner.setSelection(0);
            category.set(result.get(0));
            // 恢复该模式上次的分类筛选（分类列表就绪后）
            if (searchState.category != null) {
                for (int i = 1; i < result.size(); i++) {
                    if (searchState.category.equals(result.get(i).category())) {
                        categorySpinner.setSelection(i);
                        category.set(result.get(i));
                        break;
                    }
                }
            }
            if (search) search();
        }).start();
    }

    protected void showTranslationDialog() {
        new TranslationDialog(getContext(), repository, s -> {
            nameEditText.setText(s);
            search();
            return Unit.INSTANCE;
        }).show();
    }

    /**
     * 按分类 id 查本地化名：modrinth 为 true 时用 Modrinth 键前缀（资源包分类名中的 "+" 需去除），否则用 CurseForge 键前缀。
     * 未命中本地化串时回退原始 slug，避免把资源键名（如 modrinth_category_xxx）直接渲染到条目标签上
     */
    private String getLocalizedCategory(String category, boolean modrinth) {
        String key = modrinth
                ? "modrinth_category_" + category.replace("-", "_")
                : "curse_category_" + category;
        if (modrinth && pageId == PAGE_ID_DOWNLOAD_RESOURCE_PACK) {
            key = key.replaceAll("\\+", "");
        }
        String localized = AndroidUtilKt.getLocalizedText(getContext(), key);
        return localized.equals(key) ? category : localized;
    }

    /** 条目分类的本地化名：按条目自身平台选键前缀（单源模式条目来源即所选下载源，行为不变） */
    protected String getLocalizedCategory(RemoteMod mod, String category) {
        boolean modrinth = !(mod.getData() instanceof CurseAddon);
        return getLocalizedCategory(category, modrinth);
    }

    /**
     * 打开条目详情页（不改下载源选择，供收藏页等外部入口跳转）；
     * 调用前需确保页面模式与条目类别一致（见 switchType），保证下载回调落到正确目录
     */
    public void openModDetail(RemoteMod mod) {
        RemoteModInfoPage page = new RemoteModInfoPage(getContext(), FCLPage.PAGE_ID_TEMP, this, mod, callback);
        UIManager.getInstance().getDownloadUI().showTempPage(page);
    }

    public void jumpToModPage(RemoteMod mod) {
        String source = mod.getData() instanceof CurseAddon
                ? getContext().getString(R.string.mods_curseforge)
                : getContext().getString(R.string.mods_modrinth);
        sourceSpinner.setSelection(sourceIndexOf(source));
        downloadSource.set(source);
        RemoteModInfoPage page = new RemoteModInfoPage(getContext(), FCLPage.PAGE_ID_TEMP, this, mod, callback);
        UIManager.getInstance().getDownloadUI().showTempPage(page);
    }
}
