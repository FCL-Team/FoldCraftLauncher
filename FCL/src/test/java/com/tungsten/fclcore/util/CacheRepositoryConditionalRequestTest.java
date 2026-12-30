package com.tungsten.fclcore.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import com.tungsten.fclcore.util.io.FileUtils;

import fi.iki.elonen.NanoHTTPD;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 测试 HTTP 缓存的有效期与条件请求：仅 Last-Modified、仅 max-age 以及 ETag 优先级。
 */
public class CacheRepositoryConditionalRequestTest {

    private static final String TIMESTAMP = "Thu, 27 Oct 2022 07:23:58 GMT";
    private static final String CACHED_CONTENT = "cached content";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private interface Handler {
        NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session);
    }

    private static NanoHTTPD startServer(Handler handler) throws IOException {
        NanoHTTPD server = new NanoHTTPD(0) {
            @Override
            public Response serve(IHTTPSession session) {
                return handler.handle(session);
            }
        };
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true);
        return server;
    }

    private static NanoHTTPD.Response respond(NanoHTTPD.Response.IStatus status, String body) {
        return NanoHTTPD.newFixedLengthResponse(status, "text/plain", body);
    }

    /**
     * 模拟 FetchTask 的请求流程：携带缓存验证头，处理 304，并在收到 200 时写入缓存。
     */
    private static String request(URL url, CacheRepository repository) throws IOException {
        URLConnection conn = url.openConnection();
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept-Encoding", "identity");
        repository.injectConnection(conn);
        int responseCode = ((HttpURLConnection) conn).getResponseCode();
        if (responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) {
            return FileUtils.readText(repository.getCachedRemoteFile(conn));
        }
        try (InputStream in = conn.getInputStream()) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            repository.cacheText(text, conn);
            return text;
        }
    }

    @Test
    public void conditionalRequestWithLastModifiedOnly() throws Exception {
        AtomicInteger conditionalRequests = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            if (TIMESTAMP.equals(session.getHeaders().get("if-modified-since"))) {
                conditionalRequests.incrementAndGet();
                return respond(NanoHTTPD.Response.Status.NOT_MODIFIED, "");
            }
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, CACHED_CONTENT);
            response.addHeader("Cache-Control", "no-cache, max-age=3600");
            response.addHeader("Last-Modified", TIMESTAMP);
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals(CACHED_CONTENT, request(url, repository));

            CacheRepository reloaded = new CacheRepository();
            reloaded.changeDirectory(directory);
            assertEquals(CACHED_CONTENT, request(url, reloaded));
            assertEquals(1, conditionalRequests.get());
        } finally {
            server.stop();
        }
    }

    @Test
    public void conditionalRequestWithoutValidators() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            requests.incrementAndGet();
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, CACHED_CONTENT);
            response.addHeader("Cache-Control", "no-cache, max-age=3600");
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals(CACHED_CONTENT, request(url, repository));

            CacheRepository reloaded = new CacheRepository();
            reloaded.changeDirectory(directory);
            assertEquals(CACHED_CONTENT, request(url, reloaded));
            assertEquals(2, requests.get());
        } finally {
            server.stop();
        }
    }

    @Test
    public void maxAgeWithoutValidators() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK,
                    Integer.toString(requests.incrementAndGet()));
            response.addHeader("Cache-Control", "max-age=2");
            return response;
        });
        try {
            String baseUrl = "http://127.0.0.1:" + server.getListeningPort() + "/";
            URL url = new URL(baseUrl + "?distribution=temurin");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals("1", request(url, repository));
            assertEquals("1", FileUtils.readText(repository.getCachedRemoteFile(url, true)));
            assertEquals(1, requests.get());

            URL other = new URL(baseUrl + "?distribution=zulu");
            assertEquals("2", request(other, repository));
            assertEquals("1", FileUtils.readText(repository.getCachedRemoteFile(url, true)));
            assertEquals(2, requests.get());

            Thread.sleep(2100);
            try {
                repository.getCachedRemoteFile(url, true);
                fail("Expected CacheExpiredException");
            } catch (CacheRepository.CacheExpiredException ignored) {
            }
            assertEquals("3", request(url, repository));
            assertEquals(3, requests.get());
        } finally {
            server.stop();
        }
    }

    @Test
    public void etagTakesPrecedenceOverLastModified() throws Exception {
        NanoHTTPD server = startServer(session -> {
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, CACHED_CONTENT);
            response.addHeader("Cache-Control", "max-age=3600");
            response.addHeader("ETag", "\"v1\"");
            response.addHeader("Last-Modified", TIMESTAMP);
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals(CACHED_CONTENT, request(url, repository));

            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            repository.injectConnection(conn);
            assertEquals("\"v1\"", conn.getRequestProperty("If-None-Match"));
            assertNull(conn.getRequestProperty("If-Modified-Since"));
        } finally {
            server.stop();
        }
    }

    @Test
    public void updatedValidatorsPersistAcrossReload() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            if (calls.incrementAndGet() == 1) {
                NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, "old");
                response.addHeader("ETag", "\"old\"");
                response.addHeader("Last-Modified", TIMESTAMP);
                return response;
            }
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, "new");
            response.addHeader("ETag", "\"new\"");
            response.addHeader("Cache-Control", "max-age=3600");
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals("old", request(url, repository));
            assertEquals("new", request(url, repository));

            CacheRepository reloaded = new CacheRepository();
            reloaded.changeDirectory(directory);
            assertEquals("new", FileUtils.readText(reloaded.getCachedRemoteFile(url, true)));
        } finally {
            server.stop();
        }
    }

    @Test
    public void noStoreDirectiveIsCaseInsensitive() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, Integer.toString(requests.incrementAndGet()));
            response.addHeader("Cache-Control", "No-Store, Max-Age=3600");
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals("1", request(url, repository));
            try {
                repository.getCachedRemoteFile(url, true);
                fail("no-store response must not be cached");
            } catch (IOException ignored) {
            }
            assertEquals("2", request(url, repository));
        } finally {
            server.stop();
        }
    }

    @Test
    public void maxAgeDirectiveIsCaseInsensitive() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, Integer.toString(requests.incrementAndGet()));
            response.addHeader("Cache-Control", "Max-Age=3600");
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals("1", request(url, repository));
            assertEquals("1", FileUtils.readText(repository.getCachedRemoteFile(url, true)));
            assertEquals(1, requests.get());
        } finally {
            server.stop();
        }
    }

    @Test
    public void sharedMaxAgeDoesNotOverrideMaxAge() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        NanoHTTPD server = startServer(session -> {
            NanoHTTPD.Response response = respond(NanoHTTPD.Response.Status.OK, Integer.toString(requests.incrementAndGet()));
            response.addHeader("Cache-Control", "s-maxage=86400, Max-Age=1");
            response.addHeader("ETag", "\"v1\"");
            return response;
        });
        try {
            URL url = new URL("http://127.0.0.1:" + server.getListeningPort() + "/");
            Path directory = temporaryFolder.newFolder().toPath();
            CacheRepository repository = new CacheRepository();
            repository.changeDirectory(directory);
            assertEquals("1", request(url, repository));
            assertEquals("1", FileUtils.readText(repository.getCachedRemoteFile(url, true)));

            Thread.sleep(1100);
            try {
                repository.getCachedRemoteFile(url, true);
                fail("Expected CacheExpiredException");
            } catch (CacheRepository.CacheExpiredException ignored) {
            }
            assertEquals("2", request(url, repository));
        } finally {
            server.stop();
        }
    }
}
