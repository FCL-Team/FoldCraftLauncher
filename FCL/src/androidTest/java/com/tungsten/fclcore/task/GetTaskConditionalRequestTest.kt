package com.tungsten.fclcore.task

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tungsten.fclcore.util.CacheRepository
import fi.iki.elonen.NanoHTTPD
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/**
 * 通过真实 GetTask/FetchTask 路径验证 HTTP 缓存的新鲜命中、条件请求与持久化。
 */
@RunWith(AndroidJUnit4::class)
class GetTaskConditionalRequestTest {

    private fun startServer(handler: (NanoHTTPD.IHTTPSession) -> NanoHTTPD.Response): NanoHTTPD {
        val server = object : NanoHTTPD(0) {
            override fun serve(session: IHTTPSession): Response = handler(session)
        }
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
        return server
    }

    private fun newCacheDirectory(): File {
        val directory = File(
            ApplicationProvider.getApplicationContext<Context>().cacheDir,
            "get-task-cache-test-${System.nanoTime()}"
        )
        check(directory.mkdirs()) { "Unable to create $directory" }
        return directory
    }

    private fun get(url: URL, repository: CacheRepository): String {
        val task = GetTask(url)
        task.setCacheRepository(repository)
        return task.run()
    }

    private fun respond(body: String): NanoHTTPD.Response =
        NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/plain", body)

    @Test
    fun freshMaxAgeCacheSkipsNetworkAfterReload() {
        val requests = AtomicInteger()
        val server = startServer {
            val response = respond(requests.incrementAndGet().toString())
            response.addHeader("Cache-Control", "max-age=3600")
            response
        }
        try {
            val url = URL("http://127.0.0.1:${server.listeningPort}/")
            val directory = newCacheDirectory()

            val repository = CacheRepository()
            repository.changeDirectory(directory.toPath())
            assertEquals("1", get(url, repository))

            val reloaded = CacheRepository()
            reloaded.changeDirectory(directory.toPath())
            assertEquals("1", get(url, reloaded))
            assertEquals(1, requests.get())
        } finally {
            server.stop()
        }
    }

    @Test
    fun conditionalRequestWithLastModifiedReusesCache() {
        val conditionalRequests = AtomicInteger()
        val server = startServer { session ->
            if (TIMESTAMP == session.headers["if-modified-since"]) {
                conditionalRequests.incrementAndGet()
                NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_MODIFIED, "text/plain", "")
            } else {
                val response = respond(CONTENT)
                response.addHeader("Cache-Control", "no-cache, max-age=3600")
                response.addHeader("Last-Modified", TIMESTAMP)
                response
            }
        }
        try {
            val url = URL("http://127.0.0.1:${server.listeningPort}/")
            val directory = newCacheDirectory()

            val repository = CacheRepository()
            repository.changeDirectory(directory.toPath())
            assertEquals(CONTENT, get(url, repository))

            val reloaded = CacheRepository()
            reloaded.changeDirectory(directory.toPath())
            assertEquals(CONTENT, get(url, reloaded))
            assertEquals(1, conditionalRequests.get())
        } finally {
            server.stop()
        }
    }

    @Test
    fun updatedCacheSurvivesReload() {
        val requests = AtomicInteger()
        val server = startServer {
            if (requests.incrementAndGet() == 1) {
                val response = respond("old")
                response.addHeader("ETag", "\"old\"")
                response.addHeader("Last-Modified", TIMESTAMP)
                response
            } else {
                val response = respond("new")
                response.addHeader("ETag", "\"new\"")
                response.addHeader("Cache-Control", "max-age=3600")
                response
            }
        }
        try {
            val url = URL("http://127.0.0.1:${server.listeningPort}/")
            val directory = newCacheDirectory()

            val repository = CacheRepository()
            repository.changeDirectory(directory.toPath())
            assertEquals("old", get(url, repository))
            assertEquals("new", get(url, repository))

            val reloaded = CacheRepository()
            reloaded.changeDirectory(directory.toPath())
            assertEquals("new", get(url, reloaded))
            assertEquals(2, requests.get())
        } finally {
            server.stop()
        }
    }

    companion object {
        private const val TIMESTAMP = "Thu, 27 Oct 2022 07:23:58 GMT"
        private const val CONTENT = "cached content"
    }
}
