package com.tungsten.fcl.ui.manage;

import static com.tungsten.fclcore.util.Logging.LOG;
import static com.tungsten.fclcore.util.StringUtils.isNotBlank;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ScrollView;
import android.widget.Toast;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.mio.datastore.ModSortField;
import com.mio.datastore.ModSortManager;
import com.mio.dialog.ItemSelectionDialog;
import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.MainActivity;
import com.tungsten.fcl.game.FCLGameRepository;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.ui.TaskDialog;
import com.tungsten.fcl.ui.UIManager;
import com.tungsten.fcl.ui.download.DownloadUI;
import com.tungsten.fcl.addon.AddonProjectInfoRegistry;
import com.tungsten.fclcore.mod.ModProjectInfo;
import com.tungsten.fcl.util.TaskCancellationAction;
import com.tungsten.fclcore.download.LibraryAnalyzer;
import com.tungsten.fclcore.fakefx.beans.InvalidationListener;
import com.tungsten.fclcore.fakefx.beans.binding.Bindings;
import com.tungsten.fclcore.fakefx.beans.property.BooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.ListProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleBooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleListProperty;
import com.tungsten.fclcore.fakefx.collections.FXCollections;
import com.tungsten.fclcore.fakefx.collections.ObservableList;
import com.tungsten.fclcore.game.Version;
import com.tungsten.fclcore.mod.LocalModFile;
import com.tungsten.fclcore.mod.ModManager;
import com.tungsten.fclcore.mod.RemoteMod;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskExecutor;
import com.tungsten.fclcore.util.StringUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fcllibrary.browser.SelectedFile;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.ui.FCLPage;
import com.tungsten.fcllibrary.component.ui.PageFlows;
import com.tungsten.fcllibrary.util.LocaleUtils;
import com.mio.data.ModsChanged;
import com.tungsten.fcllibrary.component.view.FCLButton;
import com.tungsten.fcllibrary.component.view.FCLCheckBox;
import com.tungsten.fcllibrary.component.view.FCLEditText;
import com.tungsten.fcllibrary.component.view.FCLLinearLayout;
import com.tungsten.fcllibrary.component.view.FCLProgressBar;
import com.tungsten.fcllibrary.component.view.FCLTextView;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import kotlin.Unit;

public class ModListPage extends FCLPage implements ManageUI.VersionLoadable, View.OnClickListener {

    /**
     * 增量加载时每解析多少个模组刷新一次列表
     */
    private static final int BATCH_SIZE = 16;

    private static final Collator COLLATOR = Collator.getInstance();

    private final BooleanProperty modded = new SimpleBooleanProperty(this, "modded", false);
    private final ListProperty<ModInfoObject> itemsProperty = new SimpleListProperty<>(FXCollections.observableArrayList());
    /**
     * 已解析的全部模组（未过滤），勾选 enabled/disabled 时直接在其中筛选，仅在 UI 线程访问
     */
    private final List<ModInfoObject> allMods = new ArrayList<>();

    private ModManager modManager;
    private Profile profile;
    private String versionId;

    /** 最近一次扫描列表时的变化信号（ModsChanged tick），用于判断是否真的需要重扫 */
    private int loadedTick = -1;

    /** 列表扫描次数（回归测试读取：验证重进本页不会无条件重扫、tick 变化恰好补扫一次） */
    private int scanCount;

    public int getScanCount() {
        return scanCount;
    }

    private boolean isSearching = false;

    /**
     * 当前搜索条件；null 表示未输入搜索词，仅在 UI 线程访问
     */
    private Predicate<ModInfoObject> searchPredicate;

    /**
     * 当前排序维度与方向（全局持久化）；DEFAULT 为加载顺序，其余维度加载时取消增量上屏。
     * 字段不能带初始化器：onCreate 在超类构造期间回调，声明处初始化会在其之后执行并覆盖赋值
     */
    private ModSortField sortField;
    private boolean sortAscending;
    /**
     * 每次 loadMods 递增，用于丢弃在途的排序应用任务，避免旧快照覆盖重扫中的列表
     */
    private int loadGeneration = 0;

    private FCLTextView warningText;
    private ScrollView left;
    private CoordinatorLayout right;
    private FCLEditText searchBar;
    private FCLLinearLayout normalGroup;
    private FCLLinearLayout selectedGroup;
    private FCLButton addButton;
    private FCLButton checkUpdateAllButton;
    private FCLButton checkUpdateButton;
    private FCLButton refreshButton;
    private FCLButton sortButton;
    private FCLButton deleteButton;
    private FCLButton selectAllButton;
    private FCLButton selectInvertButton;
    private FCLButton cancelButton;
    private FCLProgressBar progressBar;
    private RecyclerView recyclerView;

    private FCLCheckBox enabled;
    private FCLCheckBox disabled;

    private final LocalModListAdapter adapter;

    public ModListPage(Context context, int id) {
        super(context, id, R.layout.page_manage_mod);
        adapter = new LocalModListAdapter(getContext(), this, () -> {
            calculateMod();
            return Unit.INSTANCE;
        });
        recyclerView.setAdapter(adapter);
        recyclerView.setLayoutManager(new LinearLayoutManager(context));
        Bindings.bindContent(adapter.listProperty(), itemsProperty);
        // 页面从窗口分离时取消搜索的远端查询，重新附着后恢复
        getContentView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (searchPredicate != null) {
                    adapter.startSearchQueries(itemsProperty.get());
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                adapter.cancelSearchQueries();
            }
        });

        adapter.selectedItemsProperty().addListener((InvalidationListener) observable -> switchLayout(adapter.selectedItemsProperty().getSize() > 0));

        moddedProperty().addListener(observable -> setEnable(isModded()));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        warningText = findViewById(R.id.warning);
        left = findViewById(R.id.left);
        right = findViewById(R.id.right);
        searchBar = findViewById(R.id.search_filter);
        normalGroup = findViewById(R.id.normal_layout);
        selectedGroup = findViewById(R.id.selected_layout);
        addButton = findViewById(R.id.add);
        checkUpdateAllButton = findViewById(R.id.check_update_all);
        checkUpdateButton = findViewById(R.id.check_update);
        refreshButton = findViewById(R.id.refresh);
        sortButton = findViewById(R.id.sort);
        deleteButton = findViewById(R.id.delete);
        selectAllButton = findViewById(R.id.select_all);
        selectInvertButton = findViewById(R.id.select_invert);
        cancelButton = findViewById(R.id.cancel);
        progressBar = findViewById(R.id.progress);
        recyclerView = findViewById(R.id.list);
        enabled = findViewById(R.id.enabled);
        disabled = findViewById(R.id.disabled);

        addButton.setOnClickListener(this);
        checkUpdateAllButton.setOnClickListener(this);
        checkUpdateButton.setOnClickListener(this);
        refreshButton.setOnClickListener(this);
        sortButton.setOnClickListener(this);
        deleteButton.setOnClickListener(this);
        selectAllButton.setOnClickListener(this);
        selectInvertButton.setOnClickListener(this);
        cancelButton.setOnClickListener(this);
        CompoundButton.OnCheckedChangeListener listener = (compoundButton, b) -> {
            // 直接在已加载的模组列表中筛选，避免重新扫描磁盘
            itemsProperty.setAll(filterMods(allMods));
            if (isSearching) {
                search();
            }
        };
        enabled.setOnCheckedChangeListener(listener);
        disabled.setOnCheckedChangeListener(listener);

        searchBar.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {

            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {

            }

            @Override
            public void afterTextChanged(Editable s) {
                search();
            }
        });

        sortField = ModSortManager.getField();
        sortAscending = ModSortManager.isAscending();

        // 模组目录变化（下载模组落盘/模组更新完成）后重载列表。
        // tick 与"最近一次扫描时的 tick"比较后才重扫：observe 在每次 attach 都会重放当前值，
        // 若不比较就会在每次重进本页时无条件全量重扫（解析上百个模组很贵，正是 loadVersion 同版本守卫要避免的）。
        // 下载发生在下载页（本页 detach 错过实时事件）时，tick 已前进，重进页面即可补上一次重载。
        PageFlows.observe(this, ModsChanged.getEventsFlow(), tick -> {
            if (modManager != null && refreshButton.isEnabled() && tick != loadedTick) {
                refresh();
            }
        });
    }

    @Override
    public void onClick(View v) {
        if (v == addButton) {
            add();
        }
        if (v == checkUpdateAllButton) {
            checkUpdateAllButton.setFocusable(false);
            checkUpdates(false);
        }
        if (v == checkUpdateButton) {
            checkUpdateButton.setFocusable(false);
            checkUpdates(true);
        }
        if (v == refreshButton) {
            refresh();
        }
        if (v == sortButton) {
            showSortDialog();
        }
        if (v == deleteButton) {
            FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
            builder.setCancelable(false);
            builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
            builder.setMessage(getContext().getString(R.string.button_remove_confirm));
            builder.setPositiveButton(getContext().getString(R.string.button_remove), () -> removeSelected(adapter.selectedItemsProperty()));
            builder.setNegativeButton(null);
            builder.create().show();
        }
        if (v == selectAllButton) {
            adapter.selectAll();
        }
        if (v == selectInvertButton) {
            adapter.selectInvert();
        }
        if (v == cancelButton) {
            adapter.selectedItemsProperty().clear();
        }
    }


    @Override
    public void loadVersion(Profile profile, String version) {
        // null 是合法分发（切到未选版本 Profile 的瞬态、全局设置页隔离目录回调）：
        // 本页内容依赖具体版本（resolve(null) 会 NPE），保持现状等下一个真实版本分发
        if (version == null) {
            return;
        }
        // 同一版本重复加载（如从其他页面返回时 ManageUI.onStart 触发）直接跳过，
        // 避免每次显示都全量重扫模组 zip：上百个模组时解析耗时长，
        // 且与上一次扫描交错时 calculateMod 在主线程触发 getMods 会 ANR。
        // 模组增删/更新/回滚等数据变更路径内部已有显式 loadMods 刷新。
        if (profile == this.profile && Objects.equals(version, this.versionId) && modManager != null) {
            return;
        }

        this.profile = profile;
        this.versionId = version;

        switchLayout(false);
        adapter.selectedItemsProperty().clear();
        cancelSearch();

        FCLGameRepository repository = profile.getRepository();
        Version resolved = repository.getResolvedPreservingPatchesVersion(versionId);
        LibraryAnalyzer libraryAnalyzer = LibraryAnalyzer.analyze(resolved, repository.getGameVersion(resolved).orElse(null));
        setModded(libraryAnalyzer.hasModLoader());
        loadMods(profile.getRepository().getModManager(version));
    }

    private void setEnable(boolean enable) {
        if (enable) {
            left.setVisibility(View.VISIBLE);
            right.setVisibility(View.VISIBLE);
            warningText.setVisibility(View.GONE);
        } else {
            left.setVisibility(View.GONE);
            right.setVisibility(View.GONE);
            warningText.setVisibility(View.VISIBLE);
        }
    }

    private void setLoading(boolean loading) {
        Schedulers.androidUIThread().execute(() -> {
            if (loading) {
                cancelSearch();
                searchBar.setEnabled(false);
                addButton.setEnabled(false);
                checkUpdateAllButton.setEnabled(false);
                checkUpdateButton.setEnabled(false);
                refreshButton.setEnabled(false);
                sortButton.setEnabled(false);
                deleteButton.setEnabled(false);
                selectAllButton.setEnabled(false);
                selectInvertButton.setEnabled(false);
                cancelButton.setEnabled(false);
                // 禁用筛选复选框，避免加载中勾选触发列表全量重绘（跑马灯文字重置）
                enabled.setEnabled(false);
                disabled.setEnabled(false);
                // 加载期间保持列表可见，已解析的模组会分批显示出来
                // 禁用 itemAnimator，避免逐条插入时动画堆积卡顿
                recyclerView.setItemAnimator(null);
                progressBar.setVisibility(View.VISIBLE);
            } else {
                searchBar.setEnabled(true);
                addButton.setEnabled(true);
                checkUpdateAllButton.setEnabled(true);
                checkUpdateButton.setEnabled(true);
                refreshButton.setEnabled(true);
                sortButton.setEnabled(true);
                deleteButton.setEnabled(true);
                selectAllButton.setEnabled(true);
                selectInvertButton.setEnabled(true);
                cancelButton.setEnabled(true);
                enabled.setEnabled(true);
                disabled.setEnabled(true);
                recyclerView.setItemAnimator(new DefaultItemAnimator());
                recyclerView.setVisibility(View.VISIBLE);
                progressBar.setVisibility(View.GONE);
                cancelSearch();
            }
        });
    }

    private void switchLayout(boolean select) {
        if (select) {
            normalGroup.setVisibility(View.GONE);
            selectedGroup.setVisibility(View.VISIBLE);
        } else {
            normalGroup.setVisibility(View.VISIBLE);
            selectedGroup.setVisibility(View.GONE);
        }
    }

    public void refresh() {
        loadMods(modManager);
    }

    private void loadMods(ModManager modManager) {
        this.modManager = modManager;
        loadGeneration++;
        // 记录本次扫描对应的变化信号：之后只有 tick 前进过（有新的落盘/更新）才重扫
        loadedTick = ModsChanged.getTickFlow().getValue();
        scanCount++;
        // 排序状态快照，供扫描线程使用
        ModSortField sortField = this.sortField;
        boolean sortAscending = this.sortAscending;
        // 手动排序模式下取消增量上屏：全部解析完成后一次性排序再显示
        boolean sorting = sortField != null && sortField != ModSortField.DEFAULT;
        CompletableFuture.supplyAsync(() -> {
            try {
                synchronized (ModListPage.this) {
                    setLoading(true);
                    // 清空旧列表，避免切换版本/刷新时旧内容与增量内容混合显示
                    Schedulers.androidUIThread().execute(() -> {
                        allMods.clear();
                        itemsProperty.clear();
                    });
                    // 默认模式下边扫描边分批把已解析的模组追加到列表末尾显示，无需等待全部加载完成
                    List<ModInfoObject> pending = new ArrayList<>();
                    modManager.refreshMods(mod -> {
                        pending.add(new ModInfoObject(getContext(), mod));
                        if (sorting) return;
                        if (pending.size() >= BATCH_SIZE) {
                            List<ModInfoObject> batch = new ArrayList<>(pending);
                            pending.clear();
                            Schedulers.androidUIThread().execute(() -> {
                                List<ModInfoObject> fresh = addAllMods(batch);
                                if (!fresh.isEmpty()) {
                                    itemsProperty.addAll(filterMods(fresh));
                                }
                            });
                        }
                    });
                    List<ModInfoObject> batch = new ArrayList<>(pending);
                    Schedulers.androidUIThread().execute(() -> {
                        List<ModInfoObject> fresh = addAllMods(batch);
                        if (sorting) {
                            // 排序模式下增量批不上屏，全部解析完成后一次性排序显示
                            sortList(fresh, sortField, sortAscending);
                            itemsProperty.addAll(filterMods(fresh));
                        } else if (!fresh.isEmpty()) {
                            itemsProperty.addAll(filterMods(fresh));
                        }
                    });
                    return null;
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, Schedulers.defaultScheduler()).whenCompleteAsync((result, exception) -> {
            // 已被更新的 loadMods 取代时跳过，避免旧扫描回调操作新状态（如主线程触发未加载实例的 getMods）
            if (this.modManager != modManager) return;
            // 扫描期间刷新按钮禁用，observe 的重载会被挡下：若扫描期间有模组落盘/更新（tick 前进），
            // 结束时补一次重扫，否则该次变化要等重进页面才会体现
            if (ModsChanged.getTickFlow().getValue() != loadedTick) {
                refresh();
                return;
            }
            setLoading(false);
            if (exception == null)
                try {
                    // 加载过程已把全部模组追加进列表，无需再整体刷新列表
                    calculateMod();
                    showBrokenModsDialog();
                } catch (Throwable e) {
                    LOG.log(Level.SEVERE, "Failed to load local mod list", e);
                }
            else
                LOG.log(Level.SEVERE, "Failed to load local mod list", exception);
        }, Schedulers.androidUIThread());
    }

    /** 把一批条目并入 allMods（按文件名去重，防与外部新增事件交错时重复），返回实际新增的部分；仅 UI 线程调用 */
    private List<ModInfoObject> addAllMods(List<ModInfoObject> batch) {
        List<ModInfoObject> fresh = new ArrayList<>(batch.size());
        for (ModInfoObject obj : batch) {
            boolean exists = allMods.stream().anyMatch(o -> Objects.equals(o.getModInfo().getFileName(), obj.getModInfo().getFileName()));
            if (!exists) {
                allMods.add(obj);
                fresh.add(obj);
            }
        }
        return fresh;
    }

    /**
     * 按 enabled/disabled 复选框过滤模组列表，仅在 UI 线程调用
     */
    private List<ModInfoObject> filterMods(List<ModInfoObject> list) {
        return list.stream().filter(modInfoObject -> {
            boolean active = modInfoObject.getModInfo().isActive();
            return (enabled.isChecked() && active) || (disabled.isChecked() && !active);
        }).collect(Collectors.toList());
    }

    /**
     * 加载完成后若有损坏的模组文件，弹对话框列出并询问是否删除（仅在 UI 线程调用）
     */
    private void showBrokenModsDialog() {
        List<Path> brokenFiles = modManager.getBrokenFiles();
        if (brokenFiles.isEmpty()) return;
        String names = brokenFiles.stream()
                .map(FileUtils::getName)
                .collect(Collectors.joining("\n"));
        FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
        builder.setCancelable(false);
        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
        builder.setMessage(getContext().getString(R.string.message_broken_mods, names));
        builder.setPositiveButton(getContext().getString(R.string.button_remove), () -> deleteBrokenMods(brokenFiles));
        builder.setNegativeButton(getContext().getString(R.string.button_cancel), null);
        builder.create().show();
    }

    /**
     * 删除损坏的模组文件（UI 线程）
     */
    private void deleteBrokenMods(List<Path> brokenFiles) {
        try {
            for (Path file : brokenFiles) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to delete broken mod files", e);
            Toast.makeText(getContext(), getContext().getString(R.string.message_failed), Toast.LENGTH_SHORT).show();
        }
    }

    public void add() {
        ArrayList<String> suffix = new ArrayList<>();
        suffix.add(".jar");
        suffix.add(".zip");
        suffix.add(".litemod");
        MainActivity.getInstance().fileLauncher.launchMultiSelection(null, suffix, files -> {
            if (files == null) return;

            // It's guaranteed that succeeded and failed are thread safe here.
            List<String> succeeded = new ArrayList<>(files.size());
            List<String> failed = new ArrayList<>();

            Task.runAsync(() -> {
                for (SelectedFile file : files) {
                    try {
                        String name = file.fileName(getActivity());
                        if (file.isContent()) {
                            modManager.addMod(getActivity(), file.getUri(), name);
                        } else {
                            modManager.addMod(file.getFile().toPath());
                        }
                        succeeded.add(name);
                    } catch (Exception e) {
                        LOG.log(Level.WARNING, "Unable to add mod " + file.getPath(), e);
                        failed.add(file.fileName(getActivity()));

                        // Actually addMod will not throw exceptions because FileChooser has already filtered files.
                    }
                }
            }).withRunAsync(Schedulers.androidUIThread(), () -> {
                List<String> prompt = new ArrayList<>(1);
                if (!succeeded.isEmpty())
                    prompt.add(getContext().getString(R.string.mods_add_success, String.join(", ", succeeded)));
                if (!failed.isEmpty())
                    prompt.add(getContext().getString(R.string.mods_add_failed, String.join(", ", failed)));
                FCLAlertDialog.Builder builder1 = new FCLAlertDialog.Builder(getContext());
                builder1.setCancelable(false);
                builder1.setAlertLevel(failed.isEmpty() ? FCLAlertDialog.AlertLevel.INFO : FCLAlertDialog.AlertLevel.ALERT);
                builder1.setTitle(getContext().getString(R.string.mods_add));
                builder1.setMessage(String.join("\n", prompt));
                builder1.setNegativeButton(getContext().getString(com.tungsten.fcl.R.string.dialog_positive), null);
                builder1.create().show();
                loadMods(modManager);
            }).start();
        });
    }

    public void removeSelected(ObservableList<ModInfoObject> selectedItems) {
        try {
            modManager.removeMods(selectedItems.stream()
                    .filter(Objects::nonNull)
                    .map(ModInfoObject::getModInfo)
                    .toArray(LocalModFile[]::new));
            loadMods(modManager);
        } catch (IOException ignore) {
            // Fail to remove mods if the game is running or the mod is absent.
        }
    }

    public void checkUpdates(boolean isSelected) {
        Runnable action = () -> {
            TaskDialog dialog = new TaskDialog(getContext(), TaskCancellationAction.NORMAL);
            dialog.setTitle(getContext().getString(R.string.update_checking));

            Task<?> task = Task
                    .composeAsync(() -> {
                        Optional<String> gameVersion = profile.getRepository().getGameVersion(versionId);
                        if (gameVersion.isPresent()) {
                            if (isSelected) {
                                return new ModCheckUpdatesTask(gameVersion.get(), adapter.selectedItemsProperty().stream()
                                        .filter(Objects::nonNull)
                                        .map(ModInfoObject::getModInfo)
                                        .collect(Collectors.toList()));
                            } else {
                                return new ModCheckUpdatesTask(gameVersion.get(), modManager.getMods());
                            }
                        }
                        return null;
                    })
                    .whenComplete(Schedulers.androidUIThread(), (result, exception) -> {
                        checkUpdateAllButton.setFocusable(true);
                        checkUpdateButton.setFocusable(true);
                        if (exception instanceof CancellationException) return;
                        if (exception != null || result == null) {
                            FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
                            builder.setCancelable(false);
                            builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                            builder.setTitle(getContext().getString(R.string.message_failed));
                            builder.setMessage("Failed to check updates");
                            builder.setNegativeButton(getContext().getString(com.tungsten.fcl.R.string.dialog_positive), null);
                            builder.create().show();
                        } else if (result.isEmpty()) {
                            FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
                            builder.setCancelable(false);
                            builder.setAlertLevel(FCLAlertDialog.AlertLevel.INFO);
                            builder.setMessage(getContext().getString(R.string.mods_check_updates_empty));
                            builder.setNegativeButton(getContext().getString(com.tungsten.fcl.R.string.dialog_positive), null);
                            builder.create().show();
                        } else {
                            ModUpdatesPage page = new ModUpdatesPage(getContext(), FCLPage.PAGE_ID_TEMP, this, modManager, result);
                            UIManager.getInstance().getManageUI().showTempPage(page);
                        }
                    })
                    .withStagesHint(Collections.singletonList("mods.check_updates"));
            TaskExecutor executor = task.executor();
            dialog.setExecutor(executor);
            dialog.show();
            executor.start();
        };

        if (profile.getRepository().isModpack(versionId)) {
            FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
            builder.setCancelable(false);
            builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
            builder.setMessage(getContext().getString(R.string.mods_update_modpack_mod_warning));
            builder.setPositiveButton(action::run);
            builder.setNegativeButton(null);
            builder.create().show();
        } else {
            action.run();
        }
    }

    public void download() {
        MainActivity.getInstance().refreshMenuView(null);
        MainActivity.getInstance().binding.download.setSelected(true);
        UIManager.getInstance().getDownloadUI().showDownloadPage(DownloadUI.PAGE_ID_DOWNLOAD_MOD);
    }

    public void rollback(LocalModFile from, LocalModFile to) {
        try {
            modManager.rollback(from, to);
            refresh();
        } catch (Throwable ex) {
            Toast.makeText(getContext(), getContext().getString(R.string.message_failed), Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelSearch() {
        if (isSearching) {
            isSearching = false;
            searchPredicate = null;
            searchBar.setText("");
            Bindings.bindContent(adapter.listProperty(), itemsProperty);
        }
    }

    private void search() {
        isSearching = true;
        adapter.selectedItemsProperty().clear();

        Bindings.unbindContent(adapter.listProperty(), itemsProperty);

        String queryString = searchBar.getText().toString();
        if (StringUtils.isBlank(queryString)) {
            searchPredicate = null;
            adapter.cancelSearchQueries();
            adapter.listProperty().setAll(itemsProperty.get());
        } else {
            Predicate<String> textPredicate;
            if (queryString.startsWith("regex:")) {
                try {
                    Pattern pattern = Pattern.compile(queryString.substring("regex:".length()));
                    textPredicate = s -> pattern.matcher(s).find();
                } catch (Throwable e) {
                    LOG.log(Level.WARNING, "Illegal regular expression", e);
                    return;
                }
            } else {
                String lowerQueryString = queryString.toLowerCase(Locale.ROOT);
                textPredicate = s -> s.toLowerCase(Locale.ROOT).contains(lowerQueryString);
            }

            // 任一名称命中即可：文件名、本地名称与版本、远端标题、本地化项目名
            Predicate<ModInfoObject> predicate = item -> item.getSearchableNames().stream().anyMatch(textPredicate);
            searchPredicate = predicate;
            adapter.cancelSearchQueries();
            // 一次性 setAll 整体替换（replace change），避免 clear+setAll 两段通知
            // 触发逐条增删动画造成输入时列表反复闪烁刷新
            List<ModInfoObject> filtered = itemsProperty.get().stream().filter(predicate).collect(Collectors.toList());
            adapter.listProperty().setAll(filtered);
            // 搜索结果只含当前已命中的条目；未解析条目仍需在后台获取远端标题，命中后由 onRemoteModLoaded 补入
            adapter.startSearchQueries(itemsProperty.get());
        }
    }

    /**
     * 远端信息加载完成后调用：搜索中且该条目因新获取的远端标题命中时，按基础列表顺序增量插入搜索结果，
     * 不整体刷新列表，避免打断其他可见条目的远端查询；仅在 UI 线程调用
     */
    public void onRemoteModLoaded(ModInfoObject modInfoObject) {
        Predicate<ModInfoObject> predicate = searchPredicate;
        if (!isSearching || predicate == null) return;
        if (!predicate.test(modInfoObject) || adapter.listProperty().contains(modInfoObject)) return;

        int baseIndex = itemsProperty.indexOf(modInfoObject);
        if (baseIndex < 0) return;
        // 插到基础列表中排在它前面、最近的已显示条目之后，保持与基础列表一致的顺序
        int insertIndex = 0;
        for (int i = baseIndex - 1; i >= 0; i--) {
            int index = adapter.listProperty().indexOf(itemsProperty.get(i));
            if (index >= 0) {
                insertIndex = index + 1;
                break;
            }
        }
        adapter.listProperty().add(insertIndex, modInfoObject);
    }

    /**
     * 弹出排序选项对话框；再次选择当前排序维度时切换升降序
     */
    private void showSortDialog() {
        List<String> items = new ArrayList<>();
        for (ModSortField field : ModSortField.values()) {
            String label = sortFieldLabel(field);
            if (field == sortField && field != ModSortField.DEFAULT) {
                label += sortAscending ? " ↑" : " ↓";
            }
            items.add(label);
        }
        new ItemSelectionDialog(getContext(), getContext().getString(R.string.mods_sort), items, false, sortField.ordinal(),
                (position, item) -> {
                    ModSortField clicked = ModSortField.values()[position];
                    if (clicked == sortField && clicked != ModSortField.DEFAULT) {
                        sortAscending = !sortAscending;
                    } else {
                        sortField = clicked;
                        // DEFAULT 无方向；切换到新维度时重置为升序
                        sortAscending = true;
                    }
                    ModSortManager.set(sortField, sortAscending);
                    applySorted();
                    return Unit.INSTANCE;
                }).show();
    }

    /**
     * 按当前排序状态重排并刷新列表；DEFAULT 时保持加载顺序
     */
    private void applySorted() {
        List<ModInfoObject> snapshot = new ArrayList<>(allMods);
        ModSortField sortField = this.sortField;
        boolean sortAscending = this.sortAscending;
        int generation = loadGeneration;
        Task.runAsync(() -> sortList(snapshot, sortField, sortAscending))
                .withRunAsync(Schedulers.androidUIThread(), () -> {
                    // 期间发生过重新加载时丢弃旧快照
                    if (generation != loadGeneration) return;
                    itemsProperty.setAll(filterMods(snapshot));
                    if (isSearching) {
                        search();
                    }
                })
                .start();
    }

    /**
     * 按指定维度就地排序；大小/修改时间的文件属性在排序前统一读取，避免比较时反复 IO
     */
    private static void sortList(List<ModInfoObject> mods, ModSortField sortField, boolean ascending) {
        if (sortField == ModSortField.DEFAULT) return;
        Comparator<ModInfoObject> comparator;
        switch (sortField) {
            case NAME:
                comparator = Comparator.comparing((ModInfoObject mod) -> Objects.toString(mod.getModInfo().getName(), ""), COLLATOR::compare);
                break;
            case FILE_NAME:
                comparator = Comparator.comparing((ModInfoObject mod) -> Objects.toString(mod.getModInfo().getFileName(), ""), COLLATOR::compare);
                break;
            case SIZE: {
                Map<Path, Long> sizes = new HashMap<>();
                comparator = Comparator.comparing(mod -> fileSize(mod.getModInfo().getFile(), sizes));
                break;
            }
            case DATE: {
                Map<Path, Long> times = new HashMap<>();
                comparator = Comparator.comparing(mod -> fileTime(mod.getModInfo().getFile(), times));
                break;
            }
            default:
                return;
        }
        mods.sort(ascending ? comparator : comparator.reversed());
    }

    private static long fileSize(Path file, Map<Path, Long> cache) {
        Long size = cache.get(file);
        if (size == null) {
            try {
                size = Files.size(file);
            } catch (IOException e) {
                size = 0L;
            }
            cache.put(file, size);
        }
        return size;
    }

    private static long fileTime(Path file, Map<Path, Long> cache) {
        Long time = cache.get(file);
        if (time == null) {
            try {
                time = Files.getLastModifiedTime(file).toMillis();
            } catch (IOException e) {
                time = 0L;
            }
            cache.put(file, time);
        }
        return time;
    }

    private String sortFieldLabel(ModSortField field) {
        switch (field) {
            case NAME:
                return getContext().getString(R.string.mods_sort_name);
            case FILE_NAME:
                return getContext().getString(R.string.mods_sort_file_name);
            case SIZE:
                return getContext().getString(R.string.mods_sort_size);
            case DATE:
                return getContext().getString(R.string.mods_sort_date);
            default:
                return getContext().getString(R.string.mods_sort_default);
        }
    }

    /**
     * 依已加载的模组统计启用/禁用计数并刷新复选框文案；仅 UI 线程调用
     */
    @SuppressLint("SetTextI18n")
    private void calculateMod() {
        if (enabled == null || disabled == null) return;
        long activeCount = allMods.stream().filter(modInfoObject -> modInfoObject.getModInfo().isActive()).count();
        enabled.setText(getContext().getString(R.string.enabled) + " (" + activeCount + ")");
        disabled.setText(getContext().getString(R.string.disabled) + " (" + (allMods.size() - activeCount) + ")");
    }

    public static class ModInfoObject {

        private final BooleanProperty active;
        private final LocalModFile localModFile;
        private final String title;
        private final String message;
        private final ModProjectInfo projectInfo;
        private final boolean chinese;
        private RemoteMod remoteMod;

        ModInfoObject(Context context, LocalModFile localModFile) {
            this.localModFile = localModFile;
            this.active = localModFile.activeProperty();

            StringBuilder title = new StringBuilder(localModFile.getName());
            if (isNotBlank(localModFile.getVersion()))
                title.append(" ").append(localModFile.getVersion());
            this.title = title.toString();

            StringBuilder message = new StringBuilder(localModFile.getFileName());
            if (isNotBlank(localModFile.getGameVersion()))
                message.append(", ").append(context.getString(R.string.archive_game_version)).append(": ").append(localModFile.getGameVersion());
            if (isNotBlank(localModFile.getAuthors()))
                message.append(", ").append(context.getString(R.string.archive_author)).append(": ").append(localModFile.getAuthors());
            this.message = message.toString();

            this.projectInfo = AddonProjectInfoRegistry.MOD.getInfo(localModFile.getId(), localModFile.getName());
            this.chinese = LocaleUtils.isChinese(context);
        }

        public BooleanProperty getActive() {
            return active;
        }

        String getTitle() {
            return title;
        }

        /**
         * 返回当前显示的名称：远端信息加载前为本地名称与版本，加载后为远端标题（仅中文界面且有中文主名时带中文前缀）
         */
        String getDisplayName() {
            if (remoteMod == null) return title;
            if (chinese && projectInfo != null) {
                String name = projectInfo.mainName();
                if (isNotBlank(name) && StringUtils.containsChinese(name))
                    return "[" + name + "]" + remoteMod.getTitle();
            }
            return remoteMod.getTitle();
        }

        String getSubtitle() {
            return message;
        }

        LocalModFile getModInfo() {
            return localModFile;
        }

        public ModProjectInfo getProjectInfo() {
            return projectInfo;
        }

        public RemoteMod getRemoteMod() {
            return remoteMod;
        }

        public void setRemoteMod(RemoteMod remoteMod) {
            this.remoteMod = remoteMod;
        }

        /**
         * 返回参与搜索的名称：文件名、本地名称与版本、当前显示名、远端标题、本地化项目名
         */
        List<String> getSearchableNames() {
            List<String> names = new ArrayList<>();
            names.add(localModFile.getFileName());
            names.add(title);
            names.add(getDisplayName());
            if (remoteMod != null)
                names.add(remoteMod.getTitle());
            if (projectInfo != null) {
                names.add(projectInfo.mainName());
                names.add(projectInfo.subName());
                names.add(projectInfo.abbrName());
                names.add(projectInfo.displayName());
            }
            names.removeIf(StringUtils::isBlank);
            return names;
        }
    }

    public boolean isModded() {
        return modded.get();
    }

    public BooleanProperty moddedProperty() {
        return modded;
    }

    public void setModded(boolean modded) {
        this.modded.set(modded);
    }
}
