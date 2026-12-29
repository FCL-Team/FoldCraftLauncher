/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fclcore.util;

import static com.tungsten.fclcore.util.Logging.LOG;

import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.tungsten.fclcore.util.function.ExceptionalSupplier;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fclcore.util.io.IOUtils;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BiFunction;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;

public class CacheRepository {
    private Path commonDirectory;
    private Path cacheDirectory;
    private Path indexFile;
    private FileTime indexFileLastModified;
    private Map<String, ETagItem> index;
    private final Map<String, Storage> storages = new ConcurrentHashMap<>();
    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    public void changeDirectory(Path commonDir) {
        commonDirectory = commonDir;
        cacheDirectory = commonDir.resolve("cache");
        indexFile = cacheDirectory.resolve("etag.json");

        lock.writeLock().lock();
        try {
            for (Storage storage : storages.values()) {
                storage.changeDirectory(cacheDirectory);
            }

            if (Files.isRegularFile(indexFile)) {
                FileTime lastModified = Files.getLastModifiedTime(indexFile);
                ETagIndex raw = JsonUtils.GSON.fromJson(FileUtils.readText(indexFile), ETagIndex.class);
                if (raw == null)
                    index = new HashMap<>();
                else
                    index = joinETagIndexes(raw.eTag);
                indexFileLastModified = lastModified;
            } else {
                index = new HashMap<>();
                indexFileLastModified = null;
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Unable to read index file", e);
            index = new HashMap<>();
            indexFileLastModified = null;
        } finally {
            lock.writeLock().unlock();
        }

    }

    public Path getCommonDirectory() {
        return commonDirectory;
    }

    public Path getCacheDirectory() {
        return cacheDirectory;
    }

    public Storage getStorage(String key) {
        return storages.computeIfAbsent(key, Storage::new);
    }

    protected Path getFile(String algorithm, String hash) {
        return getCacheDirectory().resolve(algorithm).resolve(hash.substring(0, 2)).resolve(hash);
    }

    protected boolean fileExists(String algorithm, String hash) {
        if (hash == null) return false;
        Path file = getFile(algorithm, hash);
        if (Files.exists(file)) {
            try {
                return DigestUtils.digestToString(algorithm, file).equalsIgnoreCase(hash);
            } catch (IOException e) {
                return false;
            }
        } else {
            return false;
        }
    }

    public void tryCacheFile(Path path, String algorithm, String hash) throws IOException {
        Path cache = getFile(algorithm, hash);
        if (Files.isRegularFile(cache)) return;
        FileUtils.copyFile(path, cache);
    }

    public Path cacheFile(Path path, String algorithm, String hash) throws IOException {
        Path cache = getFile(algorithm, hash);
        FileUtils.copyFile(path, cache);
        return cache;
    }

    public Optional<Path> checkExistentFile(Path original, String algorithm, String hash) {
        if (fileExists(algorithm, hash))
            return Optional.of(getFile(algorithm, hash));

        if (original != null && Files.exists(original)) {
            if (hash != null) {
                try {
                    String checksum = DigestUtils.digestToString(algorithm, original);
                    if (checksum.equalsIgnoreCase(hash))
                        return Optional.of(restore(original, () -> cacheFile(original, algorithm, hash)));
                } catch (IOException e) {
                    // we cannot check the hashcode.
                }
            } else {
                return Optional.of(original);
            }
        }

        return Optional.empty();
    }

    protected Path restore(Path original, ExceptionalSupplier<Path, ? extends IOException> cacheSupplier) throws IOException {
        Path cache = cacheSupplier.get();
        Files.delete(original);
        Files.createLink(original, cache);
        return cache;
    }

    public Path getCachedRemoteFile(URLConnection conn) throws IOException {
        return getCachedRemoteFile(conn.getURL(), false);
    }

    /**
     * Returns the cached file for the URL.
     *
     * @param url the remote URL
     * @param checkExpires whether to reject expired entries
     * @throws IOException if the entry is missing, invalid, unreadable, or expired when checked
     */
    public Path getCachedRemoteFile(URL url, boolean checkExpires) throws IOException {
        String key = url.toString();
        lock.readLock().lock();
        ETagItem eTagItem;
        try {
            eTagItem = index.get(key);
        } finally {
            lock.readLock().unlock();
        }
        if (eTagItem == null) throw new IOException("Cannot find the URL");
        if (checkExpires && System.currentTimeMillis() > eTagItem.expires)
            throw new CacheExpiredException(eTagItem.expires);
        if (StringUtils.isBlank(eTagItem.hash) || !fileExists(SHA1, eTagItem.hash)) throw new FileNotFoundException();
        Path file = getFile(SHA1, eTagItem.hash);
        if (Files.getLastModifiedTime(file).toMillis() != eTagItem.localLastModified) {
            String hash = DigestUtils.digestToString(SHA1, file);
            if (!Objects.equals(hash, eTagItem.hash))
                throw new IOException("This file is modified");
        }
        return file;
    }

    public void removeRemoteEntry(URLConnection conn) {
        removeRemoteEntry(conn.getURL().toString());
    }

    public void removeRemoteEntry(String url) {
        lock.writeLock().lock();
        try {
            index.remove(url);
            if (indexFile != null && Files.isRegularFile(indexFile)) {
                try {
                    saveETagIndex();
                } catch (IOException e) {
                    LOG.log(Level.WARNING, "Unable to save index file", e);
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void injectConnection(URLConnection conn) {
        String url = conn.getURL().toString();
        lock.readLock().lock();
        ETagItem eTagItem;
        try {
            eTagItem = index.get(url);
        } finally {
            lock.readLock().unlock();
        }
        if (eTagItem == null) return;
        if (StringUtils.isNotBlank(eTagItem.eTag))
            conn.setRequestProperty("If-None-Match", eTagItem.eTag);
        else if (StringUtils.isNotBlank(eTagItem.remoteLastModified))
            conn.setRequestProperty("If-Modified-Since", eTagItem.remoteLastModified);
    }

    public void cacheRemoteFile(Path downloaded, URLConnection conn) throws IOException {
        cacheData(() -> {
            String hash = DigestUtils.digestToString(SHA1, downloaded);
            Path cached = cacheFile(downloaded, SHA1, hash);
            return new CacheResult(hash, cached);
        }, conn);
    }

    public void cacheText(String text, URLConnection conn) throws IOException {
        cacheBytes(text.getBytes(UTF_8), conn);
    }

    public void cacheBytes(byte[] bytes, URLConnection conn) throws IOException {
        cacheData(() -> {
            String hash = DigestUtils.digestToString(SHA1, bytes);
            Path cached = getFile(SHA1, hash);
            FileUtils.writeBytes(cached, bytes);
            return new CacheResult(hash, cached);
        }, conn);
    }

    private static final Pattern NO_STORE = Pattern.compile("(?i)(?:^|,)\\s*no-store\\s*(?:[=,]|$)");

    private static final Pattern NO_CACHE = Pattern.compile("(?i)(?:^|,)\\s*no-cache\\s*(?:[=,]|$)");

    private static final Pattern MAX_AGE = Pattern.compile("(?i)(?:^|,)\\s*max-age\\s*=\\s*(?<time>[0-9]+)\\s*(?:,|$)");

    public synchronized void cacheData(ExceptionalSupplier<CacheResult, IOException> cacheSupplier, URLConnection conn) throws IOException {
        String eTag = conn.getHeaderField("ETag");
        String lastModified = conn.getHeaderField("Last-Modified");
        String url = conn.getURL().toString();
        long expires = 0L;
        boolean freshByMaxAge = false;

        expires:
        try {
            String cacheControl = getAllHeaderValues(conn, "Cache-Control");
            if (StringUtils.isNotBlank(cacheControl)) {
                if (NO_STORE.matcher(cacheControl).find())
                    return;

                if (NO_CACHE.matcher(cacheControl).find())
                    break expires;

                Matcher matcher = MAX_AGE.matcher(cacheControl);
                if (matcher.find()) {
                    long seconds = Long.parseLong(matcher.group("time"));
                    expires = Instant.now().plusSeconds(seconds).toEpochMilli();
                    freshByMaxAge = seconds > 0;
                    break expires;
                }
            }

            String expiresHeader = conn.getHeaderField("Expires");
            if (StringUtils.isNotBlank(expiresHeader)) {
                expires = ZonedDateTime.parse(expiresHeader.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli();
            }
        } catch (Throwable e) {
            LOG.log(Level.WARNING, "Failed to parse expires time", e);
        }

        if (!freshByMaxAge && StringUtils.isBlank(eTag) && StringUtils.isBlank(lastModified))
            return;

        CacheResult cacheResult = cacheSupplier.get();
        ETagItem eTagItem = new ETagItem(url, eTag, cacheResult.hash, Files.getLastModifiedTime(cacheResult.cachedFile).toMillis(), lastModified, expires);
        Lock writeLock = lock.writeLock();
        writeLock.lock();
        try {
            index.compute(eTagItem.url, updateEntity(eTagItem, true));
            saveETagIndex();
        } finally {
            writeLock.unlock();
        }
    }

    private static String getAllHeaderValues(URLConnection conn, String name) {
        Map<String, List<String>> headers = conn.getHeaderFields();
        if (headers == null)
            return null;

        List<String> values = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name) && entry.getValue() != null)
                values.addAll(entry.getValue());
        }
        return values.isEmpty() ? null : String.join(",", values);
    }

    private static class CacheResult {
        public String hash;
        public Path cachedFile;

        public CacheResult(String hash, Path cachedFile) {
            this.hash = hash;
            this.cachedFile = cachedFile;
        }
    }

    private BiFunction<String, ETagItem, ETagItem> updateEntity(ETagItem newItem, boolean force) {
        return (key, oldItem) -> {
            if (oldItem == null) {
                return newItem;
            } else if (force || oldItem.compareTo(newItem) < 0) {
                if (oldItem.hash != null && !oldItem.hash.equalsIgnoreCase(newItem.hash)) {
                    Path cached = getFile(SHA1, oldItem.hash);
                    try {
                        Files.deleteIfExists(cached);
                    } catch (IOException e) {
                        LOG.log(Level.WARNING, "Cannot delete old file");
                    }
                }
                return newItem;
            } else {
                return oldItem;
            }
        };
    }

    @SafeVarargs
    private final Map<String, ETagItem> joinETagIndexes(Collection<ETagItem>... indexes) {
        Map<String, ETagItem> eTags = new ConcurrentHashMap<>();

        Stream<ETagItem> stream = Arrays.stream(indexes).filter(Objects::nonNull).map(Collection::stream)
                .reduce(Stream.empty(), Stream::concat);

        stream.forEach(eTag -> {
            eTags.compute(eTag.url, updateEntity(eTag, false));
        });

        return eTags;
    }

    public void saveETagIndex() throws IOException {
        try (FileChannel channel = FileChannel.open(indexFile, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            FileLock lock = channel.lock();
            try {
                FileTime lastModified = Lang.ignoringException(() -> Files.getLastModifiedTime(indexFile));
                Map<String, ETagItem> newIndex = index;
                if (lastModified != null && (indexFileLastModified == null || indexFileLastModified.compareTo(lastModified) < 0)) {
                    ETagIndex indexOnDisk = JsonUtils.fromMaybeMalformedJson(new String(IOUtils.readFullyWithoutClosing(Channels.newInputStream(channel)), UTF_8), ETagIndex.class);
                    newIndex = joinETagIndexes(index.values(), indexOnDisk == null ? null : indexOnDisk.eTag);
                }
                channel.truncate(0);
                ByteBuffer writeTo = ByteBuffer.wrap(JsonUtils.GSON.toJson(new ETagIndex(newIndex.values())).getBytes(UTF_8));
                while (writeTo.hasRemaining()) {
                    if (channel.write(writeTo) == 0) {
                        throw new IOException("No value is written");
                    }
                }
                this.index = newIndex;
                this.indexFileLastModified = Files.getLastModifiedTime(indexFile);
            } finally {
                lock.release();
            }
        }
    }

    private static final class ETagIndex {
        private final Collection<ETagItem> eTag;

        public ETagIndex() {
            this.eTag = new HashSet<>();
        }

        public ETagIndex(Collection<ETagItem> eTags) {
            this.eTag = new HashSet<>(eTags);
        }
    }

    private static final class ETagItem {
        private final String url;
        private final String eTag;
        private final String hash;
        @SerializedName("local")
        private final long localLastModified;
        @SerializedName("remote")
        private final String remoteLastModified;
        private final long expires;

        /**
         * For Gson.
         */
        public ETagItem() {
            this(null, null, null, 0, null, 0);
        }

        public ETagItem(String url, String eTag, String hash, long localLastModified, String remoteLastModified, long expires) {
            this.url = url;
            this.eTag = eTag;
            this.hash = hash;
            this.localLastModified = localLastModified;
            this.remoteLastModified = remoteLastModified;
            this.expires = expires;
        }

        public int compareTo(ETagItem other) {
            if (!url.equals(other.url))
                throw new IllegalArgumentException();

            ZonedDateTime thisTime = Lang.ignoringException(() -> ZonedDateTime.parse(remoteLastModified, DateTimeFormatter.RFC_1123_DATE_TIME), null);
            ZonedDateTime otherTime = Lang.ignoringException(() -> ZonedDateTime.parse(other.remoteLastModified, DateTimeFormatter.RFC_1123_DATE_TIME), null);
            if (thisTime == null && otherTime == null) return 0;
            else if (thisTime == null) return -1;
            else if (otherTime == null) return 1;
            else return thisTime.compareTo(otherTime);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            ETagItem eTagItem = (ETagItem) o;
            return localLastModified == eTagItem.localLastModified &&
                    expires == eTagItem.expires &&
                    Objects.equals(url, eTagItem.url) &&
                    Objects.equals(eTag, eTagItem.eTag) &&
                    Objects.equals(hash, eTagItem.hash) &&
                    Objects.equals(remoteLastModified, eTagItem.remoteLastModified);
        }

        @Override
        public int hashCode() {
            return Objects.hash(url, eTag, hash, localLastModified, remoteLastModified, expires);
        }
    }

    /**
     * Universal cache
     */
    public static final class Storage {
        private final String name;
        private Map<String, Object> storage;
        private final ReadWriteLock lock = new ReentrantReadWriteLock();
        private Path indexFile;

        public Storage(String name) {
            this.name = name;
        }

        public Object getEntry(String key) {
            lock.readLock().lock();
            try {
                return storage.get(key);
            } finally {
                lock.readLock().unlock();
            }
        }

        public void putEntry(String key, Object value) {
            lock.writeLock().lock();
            try {
                storage.put(key, value);
                saveToFile();
            } finally {
                lock.writeLock().unlock();
            }
        }

        private void joinEntries(Map<String, Object> storage) {
            this.storage.putAll(storage);
        }

        private void changeDirectory(Path cacheDirectory) {
            lock.writeLock().lock();
            try {
                indexFile = cacheDirectory.resolve(name + ".json");
                if (Files.isRegularFile(indexFile)) {
                    joinEntries(JsonUtils.fromNonNullJson(FileUtils.readText(indexFile), new TypeToken<Map<String, Object>>() {
                    }.getType()));
                }
            } catch (IOException | JsonParseException e) {
                LOG.log(Level.WARNING, "Unable to read storage {" + name + "} file");
            } finally {
                lock.writeLock().unlock();
            }
        }

        public void saveToFile() {
            try (FileChannel channel = FileChannel.open(indexFile, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
                FileLock lock = channel.lock();
                try {
                    Map<String, Object> indexOnDisk = JsonUtils.fromMaybeMalformedJson(new String(IOUtils.readFullyWithoutClosing(Channels.newInputStream(channel)), UTF_8), new TypeToken<Map<String, Object>>() {
                    }.getType());
                    if (indexOnDisk == null) indexOnDisk = new HashMap<>();
                    indexOnDisk.putAll(storage);
                    channel.truncate(0);
                    channel.write(ByteBuffer.wrap(JsonUtils.GSON.toJson(storage).getBytes(UTF_8)));
                    this.storage = indexOnDisk;
                } finally {
                    lock.release();
                }
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Unable to write storage {" + name + "} file");
            }
        }
    }

    private static CacheRepository instance = new CacheRepository();

    public static CacheRepository getInstance() {
        return instance;
    }

    public static void setInstance(CacheRepository instance) {
        CacheRepository.instance = instance;
    }

    public static class CacheExpiredException extends IOException {
        private final long expires;

        public CacheExpiredException(long expires) {
            this.expires = expires;
        }

        public CacheExpiredException(String message, long expires) {
            super(message);
            this.expires = expires;
        }

        public long getExpires() {
            return expires;
        }
    }

    public static final String SHA1 = "SHA-1";
}
