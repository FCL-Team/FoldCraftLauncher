package com.tungsten.fcl.ui.manage;

import com.tungsten.fclcore.mod.LocalModFile;
import com.tungsten.fclcore.mod.RemoteMod;
import com.tungsten.fclcore.mod.curse.CurseForgeRemoteModRepository;
import com.tungsten.fclcore.mod.curse.CurseForgeRemoteModRepository.FileListQuery;
import com.tungsten.fclcore.task.CompletableFutureTask;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskCompletableFuture;
import com.tungsten.fclcore.util.Logging;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tungsten.fclcore.mod.curse.CurseForgeRemoteModRepository.FINGERPRINT_BATCH_SIZE;

public class ModCheckUpdatesTask extends Task<List<LocalModFile.ModUpdate>> {
    private final String gameVersion;
    private final List<Path> modFiles;
    private final List<Task<LocalModFile.ModUpdate>> dependents;
    private final Map<Path, FingerprintBatch> fingerprintBatches = new HashMap<>();
    private final ConcurrentMap<FileListQuery, FutureTask<List<RemoteMod.Version>>> curseForgeFileLists = new ConcurrentHashMap<>();

    public ModCheckUpdatesTask(String gameVersion, Collection<LocalModFile> mods) {
        this.gameVersion = gameVersion;
        List<LocalModFile> modList = List.copyOf(mods);
        this.modFiles = modList.stream().map(LocalModFile::getFile).distinct().toList();
        this.dependents = modList.stream().map(this::createModTask).toList();

        setStage("mods.check_updates");
        getProperties().put("total", dependents.size());
    }

    private Task<LocalModFile.ModUpdate> createModTask(LocalModFile mod) {
        Task<LocalModFile.ModUpdate> curseForge = modFiles.size() > 1
                ? fingerprintBatch(mod.getFile()).thenApplyAsync(Schedulers.io(),
                versions -> checkUpdates(mod, RemoteMod.Type.CURSEFORGE, versions))
                : Task.supplyAsync(Schedulers.io(),
                () -> checkUpdates(mod, RemoteMod.Type.CURSEFORGE, Map.of()));
        curseForge.setName(mod.getFileName()).setSignificance(TaskSignificance.MAJOR);
        Task<LocalModFile.ModUpdate> modrinth = Task.supplyAsync(Schedulers.io(),
                        () -> checkUpdates(mod, RemoteMod.Type.MODRINTH, Map.of()))
                .setSignificance(TaskSignificance.MINOR);
        return new CompletableFutureTask<LocalModFile.ModUpdate>() {
            @Override
            public CompletableFuture<LocalModFile.ModUpdate> getFuture(TaskCompletableFuture executor) {
                return executor.one(curseForge).thenCombineAsync(executor.one(modrinth),
                        ModCheckUpdatesTask::pickLatest, Schedulers.io());
            }
        }.setName(mod.getFileName()).setSignificance(TaskSignificance.MINOR)
                .withCounter("mods.check_updates");
    }

    private Task<Map<Path, Optional<RemoteMod.Version>>> fingerprintBatch(Path file) {
        return new CompletableFutureTask<Map<Path, Optional<RemoteMod.Version>>>() {
            @Override
            public CompletableFuture<Map<Path, Optional<RemoteMod.Version>>> getFuture(TaskCompletableFuture executor) {
                return fingerprintBatches.get(file).getFuture(executor);
            }
        }.setSignificance(TaskSignificance.MINOR);
    }

    private final class FingerprintBatch {
        private final List<Path> files;
        private CompletableFuture<Map<Path, Optional<RemoteMod.Version>>> future;

        private FingerprintBatch(List<Path> files) {
            this.files = files;
        }

        private synchronized CompletableFuture<Map<Path, Optional<RemoteMod.Version>>> getFuture(TaskCompletableFuture executor) {
            if (future == null) {
                future = executor.one(Task.supplyAsync(Schedulers.io(),
                                () -> CurseForgeRemoteModRepository.getRemoteVersionsByLocalFiles(files, ModCheckUpdatesTask.this::isCancelled))
                        .setSignificance(TaskSignificance.MINOR));
            }
            return future;
        }
    }

    private LocalModFile.ModUpdate checkUpdates(LocalModFile mod, RemoteMod.Type source,
                                                Map<Path, Optional<RemoteMod.Version>> currentVersions) {
        if (isCancelled()) throw new CancellationException();
        try {
            return mod.checkUpdates(gameVersion, source, currentVersions, this::getCurseForgeFileList);
        } catch (IOException e) {
            Logging.LOG.log(Level.WARNING, String.format("Cannot check update for mod %s.", mod.getFileName()), e);
            return null;
        }
    }

    @Nullable
    private static LocalModFile.ModUpdate pickLatest(@Nullable LocalModFile.ModUpdate first, @Nullable LocalModFile.ModUpdate second) {
        if (first == null) return second;
        if (second == null) return first;
        return first.getCandidates().get(0).datePublished().isBefore(second.getCandidates().get(0).datePublished())
                ? second : first;
    }

    private Stream<RemoteMod.Version> getCurseForgeFileList(FileListQuery query) throws IOException {
        FutureTask<List<RemoteMod.Version>> request = curseForgeFileLists.computeIfAbsent(query,
                key -> new FutureTask<>(() -> key.fetch().toList()));
        request.run();
        try {
            return request.get().stream();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } catch (ExecutionException e) {
            curseForgeFileLists.remove(query, request);
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw cause instanceof IOException io ? io : new IOException(cause);
        }
    }

    @Override
    public boolean doPreExecute() {
        return true;
    }

    @Override
    public void preExecute() {
        notifyPropertiesChanged();
        curseForgeFileLists.clear();
        fingerprintBatches.clear();
        if (modFiles.size() > 1) {
            for (int start = 0; start < modFiles.size(); start += FINGERPRINT_BATCH_SIZE) {
                List<Path> files = modFiles.subList(start, Math.min(start + FINGERPRINT_BATCH_SIZE, modFiles.size()));
                FingerprintBatch batch = new FingerprintBatch(files);
                files.forEach(file -> fingerprintBatches.put(file, batch));
            }
        }
    }

    @Override
    public Collection<? extends Task<?>> getDependents() {
        return dependents;
    }

    @Override
    public boolean isRelyingOnDependents() {
        return false;
    }

    @Override
    public void execute() {
        setResult(dependents.stream()
                .map(Task::getResult)
                .filter(Objects::nonNull)
                .collect(Collectors.toList()));
    }
}
