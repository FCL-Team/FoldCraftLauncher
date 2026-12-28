package com.tungsten.fclcore.mod;

import static com.tungsten.fclcore.util.Logging.LOG;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.stream.Stream;
import java.util.stream.Collectors;

/**
 * 模组前置依赖解析器：从某个远程版本出发，递归解析全部 REQUIRED 前置模组，
 * 为每个前置挑选兼容目标实例加载器与当前游戏版本的最新文件。
 * BFS + 已访问集合防循环依赖；解析在后台线程执行，单个失败不影响其余。
 * 去重：先按文件名快速检测本地是否已有同一文件（零网络开销），再通过当前下载源的
 * 远程反查（CurseForge 文件指纹 / Modrinth SHA-1）做项目级检测，两者命中都跳过下载；
 * 本体已安装时只跳过本体，前置仍会解析并安装。
 */
public final class ModDependenciesResolver {

    /** 防御性上限：防止病态依赖图产生过大的下载列表 */
    private static final int MAX_DEPENDENCIES = 50;

    /** 一个已选定版本的前置模组 */
    public record ResolvedDependency(RemoteMod mod, RemoteMod.Version version) {
    }

    /** 解析结果：待下载的前置列表、解析失败数、因本地已安装而跳过的数量，以及本体是否已安装 */
    public record Result(List<ResolvedDependency> dependencies, List<String> failedTitles,
                         boolean rootInstalled, int installedSkipped) {
    }

    /** 本地已安装索引：文件名即时收集（零网络），项目 id 反查在首次需要时才执行 */
    private static final class InstalledIndex {
        private final RemoteModRepository repository;
        private final Path modsDirectory;
        private final Set<String> filenames = new HashSet<>();
        private Set<String> projectIds;

        InstalledIndex(RemoteModRepository repository, Path modsDirectory) {
            this.repository = repository;
            this.modsDirectory = modsDirectory;
            if (modsDirectory != null && Files.isDirectory(modsDirectory)) {
                try (Stream<Path> files = Files.list(modsDirectory)) {
                    files.filter(path -> path.toString().endsWith(".jar"))
                            .forEach(path -> filenames.add(path.getFileName().toString()));
                } catch (IOException e) {
                    LOG.log(Level.WARNING, "Failed to list installed mods", e);
                }
            }
        }

        boolean containsFilename(@Nullable String filename) {
            return filename != null && filenames.contains(filename);
        }

        boolean containsProject(@Nullable String projectId) {
            if (projectId == null)
                return false;
            if (projectIds == null)
                projectIds = collectProjectIds();
            return projectIds.contains(projectId);
        }

        private Set<String> collectProjectIds() {
            Set<String> ids = new HashSet<>();
            if (repository == null || modsDirectory == null || !Files.isDirectory(modsDirectory))
                return ids;
            try (Stream<Path> files = Files.list(modsDirectory)) {
                files.filter(path -> path.toString().endsWith(".jar")).forEach(path -> {
                    try {
                        repository.getRemoteVersionByLocalFile(null, path)
                                .ifPresent(version -> {
                                    if (version.modid() != null)
                                        ids.add(version.modid());
                                });
                    } catch (IOException e) {
                        LOG.log(Level.FINE, "Skip unidentifiable local mod " + path, e);
                    }
                });
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Failed to scan installed mods for deduplication", e);
            }
            return ids;
        }
    }

    private ModDependenciesResolver() {
    }

    public static Result resolve(RemoteMod.Version root, @Nullable Path modsDirectory,
                                 @Nullable RemoteModRepository repository) {
        return resolve(root, modsDirectory, repository, null);
    }

    /**
     * 解析 root 版本的全部必需前置（含传递依赖）。
     * 前置的游戏版本以 root 自身的 gameVersions 元数据为准；加载器则以目标实例
     * 实际安装的加载器（targetLoaders）为准，而不是 root 文件标注的全部加载器：
     * 通用包（如同时标注 Fabric + NeoForge 的 Zoomify）会把两个加载器的前置都
     * 列为必需，若按 root 的标注选文件，就会给 Fabric 实例下到 NeoForge 版前置
     * （Kotlin for Forge、NeoForge 版 YetAnotherConfigLib，见 issue #2129）。
     * 只为其他加载器提供文件的前置视为与目标实例无关，静默跳过；明确标注了
     * 其他加载器的文件绝不作为兜底下载，无加载器标注的文件仍可入选。
     * 本体已安装时跳过本体下载，但仍会解析并安装其缺失的前置。
     *
     * @param modsDirectory mods 目录，用于本地去重检测；repository 为当前下载源
     * @param targetLoaders 目标实例的加载器集合；为空/null 时退回 root 自身标注
     */
    public static Result resolve(RemoteMod.Version root, @Nullable Path modsDirectory,
                                 @Nullable RemoteModRepository repository,
                                 @Nullable Collection<ModLoaderType> targetLoaders) {
        List<ResolvedDependency> resolved = new ArrayList<>();
        List<String> failedTitles = new ArrayList<>();
        InstalledIndex installed = modsDirectory != null && repository != null
                ? new InstalledIndex(repository, modsDirectory)
                : null;

        // 本体已安装：跳过本体下载，但前置仍照常解析安装
        boolean rootInstalled = installed != null &&
                (installed.containsFilename(getFilename(root)) || installed.containsProject(root.modid()));
        int installedSkipped = 0;

        if (root.gameVersions() == null || root.gameVersions().isEmpty()
                || root.dependencies() == null || root.dependencies().isEmpty())
            return new Result(resolved, failedTitles, rootInstalled, installedSkipped);

        Set<String> visited = new HashSet<>();
        if (root.modid() != null)
            visited.add(root.modid());

        Deque<RemoteMod.Dependency> queue = new ArrayDeque<>(root.dependencies());
        while (!queue.isEmpty()) {
            if (resolved.size() >= MAX_DEPENDENCIES) {
                LOG.log(Level.WARNING, "Too many mod dependencies (> " + MAX_DEPENDENCIES + "), truncating");
                break;
            }
            RemoteMod.Dependency dependency = queue.poll();
            // 仅自动下载必需的前置；其余类型（可选/内嵌/工具/不兼容/损坏）一律忽略
            if (dependency.getType() != RemoteMod.DependencyType.REQUIRED)
                continue;
            String id = dependency.getId();
            if (id == null || !visited.add(id))
                continue;
            // 项目 id 已在本地（零网络；文件名在选版本前未知，无法提前检测）
            if (installed != null && installed.containsProject(id)) {
                installedSkipped++;
                continue;
            }

            try {
                RemoteMod mod = dependency.load();
                Selection selection = findLatestCompatible(dependency.getRemoteModRepository(), id,
                        root.gameVersions(), effectiveLoaders(root, targetLoaders));
                RemoteMod.Version best = selection.version();
                if (best == null) {
                    // 通用包为其他加载器声明的前置与目标实例无关，静默跳过不算失败
                    if (selection.otherLoaderOnly()) {
                        LOG.log(Level.FINE, "Skip dependency " + id + " only available for other mod loaders");
                    } else {
                        failedTitles.add(mod.getTitle());
                    }
                    continue;
                }
                // 选定版本后再按文件名快速检测：本地已有同一文件则跳过（零网络开销）
                if (installed != null && installed.containsFilename(getFilename(best))) {
                    installedSkipped++;
                    continue;
                }
                resolved.add(new ResolvedDependency(mod, best));
                // 传递依赖：选定版本自身的必需前置也加入队列（visited 保证闭环收敛）
                if (best.dependencies() != null)
                    queue.addAll(best.dependencies());
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Failed to resolve mod dependency " + id, e);
                failedTitles.add(id);
            }
        }
        return new Result(resolved, failedTitles, rootInstalled, installedSkipped);
    }

    private static String getFilename(RemoteMod.Version version) {
        return version.file() != null ? version.file().filename() : null;
    }

    /** 选版结果：version 为空时，otherLoaderOnly 表示该前置只为其他加载器提供文件 */
    private record Selection(@Nullable RemoteMod.Version version, boolean otherLoaderOnly) {
    }

    /**
     * 生效的加载器集合：目标实例已知时以实例为准，并与 root 标注取交集
     * （通用包标注 Fabric + NeoForge、实例是 Fabric 时只认 Fabric）；
     * 交集为空（root 标注缺失/不全或与实例不一致）时仍以实例为准，
     * 因为文件最终落在该实例的 mods 目录。实例未知时退回 root 标注。
     */
    @Nullable
    private static List<ModLoaderType> effectiveLoaders(RemoteMod.Version root,
                                                        @Nullable Collection<ModLoaderType> targetLoaders) {
        if (targetLoaders == null || targetLoaders.isEmpty())
            return root.loaders();
        // 兼容关系：Quilt 能运行 Fabric 模组、Cleanroom 能运行 Forge 模组，
        // 否则这类实例的 Fabric/Forge 前置会被误判为其他加载器而跳过
        Set<ModLoaderType> acceptable = new HashSet<>(targetLoaders);
        if (acceptable.contains(ModLoaderType.QUILT))
            acceptable.add(ModLoaderType.FABRIC);
        if (acceptable.contains(ModLoaderType.CLEANROOM))
            acceptable.add(ModLoaderType.FORGE);
        if (root.loaders() != null && !root.loaders().isEmpty()) {
            List<ModLoaderType> intersection = root.loaders().stream()
                    .filter(acceptable::contains)
                    .collect(Collectors.toList());
            if (!intersection.isEmpty())
                return intersection;
        }
        return new ArrayList<>(acceptable);
    }

    /**
     * 在仓库中挑选兼容的最新版本（发布日期最大者）：
     * gameVersions 与 root 存在交集即兼容；加载器必须与生效集合交集，
     * 无加载器标注的文件可作兜底入选，但明确标注其他加载器的文件绝不下载——
     * 此前无精确匹配时回退到任意加载器，正是下错 NeoForge 版前置的原因之一。
     * 过滤掉无法下载或无日期信息的条目。
     */
    private static Selection findLatestCompatible(RemoteModRepository repository, String modId,
                                                  List<String> gameVersions, @Nullable List<ModLoaderType> loaders) throws IOException {
        List<RemoteMod.Version> all = repository.getRemoteVersionsById(modId)
                .filter(v -> v.datePublished() != null && v.file() != null && v.file().url() != null)
                .collect(Collectors.toList());
        List<RemoteMod.Version> candidates = all.stream()
                .filter(v -> intersects(v.gameVersions(), gameVersions))
                .collect(Collectors.toList());
        if (candidates.isEmpty())
            return new Selection(null, false);
        if (loaders != null && !loaders.isEmpty()) {
            List<RemoteMod.Version> precise = candidates.stream()
                    .filter(v -> intersects(v.loaders(), loaders))
                    .collect(Collectors.toList());
            if (!precise.isEmpty()) {
                candidates = precise;
            } else {
                List<RemoteMod.Version> unannotated = candidates.stream()
                        .filter(v -> v.loaders() == null || v.loaders().isEmpty())
                        .collect(Collectors.toList());
                if (unannotated.isEmpty()) {
                    // 游戏版本匹配的文件全部明确标注其他加载器：若该项目根本没有
                    // 目标加载器的文件，说明它是通用包为其他加载器声明的前置，
                    // 与目标实例无关；若有目标加载器文件但游戏版本不匹配，则是真失败
                    boolean hasTargetLoaderFile = all.stream()
                            .anyMatch(v -> intersects(v.loaders(), loaders));
                    return new Selection(null, !hasTargetLoaderFile);
                }
                candidates = unannotated;
            }
        }
        return new Selection(candidates.stream()
                .max(Comparator.comparing(RemoteMod.Version::datePublished))
                .orElse(null), false);
    }

    private static boolean intersects(@Nullable List<?> a, @Nullable List<?> b) {
        if (a == null || b == null)
            return false;
        for (Object item : a)
            if (b.contains(item))
                return true;
        return false;
    }
}