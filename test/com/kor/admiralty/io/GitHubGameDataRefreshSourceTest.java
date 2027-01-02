/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.kor.admiralty.io;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link GitHubGameDataRefreshSource} HTTP transport timeouts,
 * redirect policy, non-200 failure handling, and interruption behavior behind
 * the package-private {@link GameDataRefreshSource} seam.
 */
class GitHubGameDataRefreshSourceTest {

    @TempDir
    Path tempDir;

    /**
     * Verifies the production {@link HttpClient} configures a 15-second connect
     * timeout and {@link HttpClient.Redirect#NORMAL}.
     */
    @Test
    void defaultHttpClientConfiguresFifteenSecondConnectTimeoutAndNormalRedirects() {
        try (HttpClient client = GitHubGameDataRefreshSource.createDefaultHttpClient()) {
            assertEquals(Optional.of(Duration.ofSeconds(15)), client.connectTimeout());
            assertEquals(HttpClient.Redirect.NORMAL, client.followRedirects());
        }
    }

    /**
     * Verifies manifest and GameData requests target the GitHub raw URLs with a
     * 15-second request timeout and return the 200 response stream.
     *
     * @throws IOException if reading the response stream fails
     */
    @Test
    void openManifestAndGameDataSendGetWithFifteenSecondTimeoutAndReturnBody() throws IOException {
        ScriptedHttpClient client = new ScriptedHttpClient();
        client.enqueue(200, new ByteArrayInputStream("manifest-bytes".getBytes(StandardCharsets.UTF_8)));
        client.enqueue(200, new ByteArrayInputStream("ships-csv-bytes".getBytes(StandardCharsets.UTF_8)));
        GitHubGameDataRefreshSource source = new GitHubGameDataRefreshSource(client);

        String manifestText;
        try (InputStream stream = source.openManifest()) {
            manifestText = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String shipsText;
        try (InputStream stream = source.openGameData("ships.csv")) {
            shipsText = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertEquals("manifest-bytes", manifestText);
        assertEquals("ships-csv-bytes", shipsText);
        assertEquals(2, client.requests.size());
        assertEquals("GET", client.requests.getFirst().method());
        assertEquals(
                URI.create("https://github.com/evildarkarchon/sto-aso/raw/master/data/hashes.md5"),
                client.requests.getFirst().uri());
        assertEquals(Optional.of(Duration.ofSeconds(15)), client.requests.getFirst().timeout());
        assertEquals("GET", client.requests.get(1).method());
        assertEquals(
                URI.create("https://github.com/evildarkarchon/sto-aso/raw/master/data/ships.csv"),
                client.requests.get(1).uri());
        assertEquals(Optional.of(Duration.ofSeconds(15)), client.requests.get(1).timeout());
    }

    /**
     * Verifies non-200 HTTP responses fail with {@link IOException} containing
     * the status code and close their response stream.
     *
     * @param statusCode non-200 HTTP status returned by the server
     */
    @ParameterizedTest
    @ValueSource(ints = {302, 404, 500, 503})
    void non200StatusThrowsIoExceptionAndClosesResponseBody(int statusCode) {
        AtomicBoolean closed = new AtomicBoolean();
        InputStream trackedBody = new ByteArrayInputStream("error-body".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };
        ScriptedHttpClient client = new ScriptedHttpClient();
        client.enqueue(statusCode, trackedBody);
        GitHubGameDataRefreshSource source = new GitHubGameDataRefreshSource(client);

        IOException failure = assertThrows(IOException.class, source::openManifest);

        assertTrue(failure.getMessage().contains(Integer.toString(statusCode)),
                () -> "Expected status code in message, got: " + failure.getMessage());
        assertTrue(closed.get(), "Non-200 response body must be closed");
    }

    /**
     * Verifies a close failure on a non-200 response body is attached as
     * suppressed without masking the HTTP status failure.
     */
    @Test
    void non200CloseFailureIsAttachedAsSuppressed() {
        IOException closeFailure = new IOException("simulated close failure");
        InputStream failingBody = new ByteArrayInputStream(new byte[0]) {
            @Override
            public void close() throws IOException {
                throw closeFailure;
            }
        };
        ScriptedHttpClient client = new ScriptedHttpClient();
        client.enqueue(502, failingBody);
        GitHubGameDataRefreshSource source = new GitHubGameDataRefreshSource(client);

        IOException failure = assertThrows(IOException.class, () -> source.openGameData("events.csv"));

        assertTrue(failure.getMessage().contains("502"));
        assertEquals(1, failure.getSuppressed().length);
        assertSame(closeFailure, failure.getSuppressed()[0]);
    }

    /**
     * Verifies an interrupted HTTP send restores the calling thread's interrupt
     * status and reports {@link InterruptedIOException}.
     */
    @Test
    void interruptedSendRestoresInterruptFlagAndThrowsInterruptedIoException() {
        InterruptedException interrupted = new InterruptedException("simulated interrupt");
        ScriptedHttpClient client = new ScriptedHttpClient();
        client.fail(interrupted);
        GitHubGameDataRefreshSource source = new GitHubGameDataRefreshSource(client);

        try {
            InterruptedIOException failure = assertThrows(InterruptedIOException.class, source::openManifest);
            assertSame(interrupted, failure.getCause());
            assertTrue(Thread.currentThread().isInterrupted(), "Interrupt status must be restored");
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * Verifies HTTP timeouts and non-200 responses flow through
     * {@link GameDataRefresh} as {@link GameDataRefreshOutcome.FailureCategory#REMOTE_ACQUISITION}.
     */
    @Test
    void timeoutAndNon200MapToRemoteAcquisitionFailureInGameDataRefresh() {
        HttpTimeoutException timeout = new HttpTimeoutException("request timed out");
        ScriptedHttpClient timeoutClient = new ScriptedHttpClient();
        timeoutClient.fail(timeout);
        GameDataRefresh timeoutRefresh = new GameDataRefresh(tempDir, new GitHubGameDataRefreshSource(timeoutClient));

        GameDataRefreshOutcome timeoutOutcome = timeoutRefresh.refresh();

        assertEquals(GameDataRefreshOutcome.Status.FAILED, timeoutOutcome.status());
        assertEquals(
                GameDataRefreshOutcome.FailureCategory.REMOTE_ACQUISITION,
                timeoutOutcome.failureCategory().orElseThrow());
        assertSame(timeout, timeoutOutcome.diagnosticCause().orElseThrow());

        ScriptedHttpClient notFoundClient = new ScriptedHttpClient();
        notFoundClient.enqueue(404, new ByteArrayInputStream(new byte[0]));
        GameDataRefresh notFoundRefresh = new GameDataRefresh(tempDir, new GitHubGameDataRefreshSource(notFoundClient));

        GameDataRefreshOutcome notFoundOutcome = notFoundRefresh.refresh();

        assertEquals(GameDataRefreshOutcome.Status.FAILED, notFoundOutcome.status());
        assertEquals(
                GameDataRefreshOutcome.FailureCategory.REMOTE_ACQUISITION,
                notFoundOutcome.failureCategory().orElseThrow());
        assertInstanceOf(IOException.class, notFoundOutcome.diagnosticCause().orElseThrow());
    }

    /**
     * Verifies the real production {@link HttpClient} configuration follows a
     * redirect to 200 and rejects a 404 over a local loopback server.
     *
     * @throws IOException if the loopback server cannot start or serve responses
     */
    @Test
    void productionHttpClientFollowsNormalRedirectAndRejects404OverLoopback() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        byte[] payload = "ships.csv=abc\n".getBytes(StandardCharsets.UTF_8);
        server.createContext("/raw/data/hashes.md5", exchange -> {
            exchange.getResponseHeaders().add("Location", "/redirected/hashes.md5");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/redirected/hashes.md5", exchange -> {
            exchange.sendResponseHeaders(200, payload.length);
            exchange.getResponseBody().write(payload);
            exchange.close();
        });
        server.createContext("/raw/data/ships.csv", exchange -> {
            byte[] missing = "not found".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, missing.length);
            exchange.getResponseBody().write(missing);
            exchange.close();
        });
        server.start();
        try (HttpClient client = GitHubGameDataRefreshSource.createDefaultHttpClient()) {
            String template = "http://127.0.0.1:" + server.getAddress().getPort() + "/raw/%s";
            GitHubGameDataRefreshSource source = new GitHubGameDataRefreshSource(client, template);

            String manifest;
            try (InputStream stream = source.openManifest()) {
                manifest = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            assertEquals("ships.csv=abc\n", manifest);

            IOException failure = assertThrows(IOException.class, () -> source.openGameData("ships.csv"));
            assertTrue(failure.getMessage().contains("404"));
        } finally {
            server.stop(0);
        }
    }

    /**
     * Minimal deterministic {@link HttpClient} for verifying request formation,
     * status checks, stream closure, and transport errors without network I/O.
     */
    private static final class ScriptedHttpClient extends HttpClient {

        private final Queue<ScriptedReply> replies = new ArrayDeque<>();
        private final List<HttpRequest> requests = new ArrayList<>();

        private void enqueue(int statusCode, InputStream body) {
            replies.add(new ScriptedReply(statusCode, body, null));
        }

        private void fail(Throwable failure) {
            replies.add(new ScriptedReply(0, null, failure));
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler)
                throws IOException, InterruptedException {
            requests.add(request);
            ScriptedReply reply = replies.poll();
            if (reply == null) {
                throw new AssertionError("No scripted HTTP reply queued for " + request.uri());
            }
            if (reply.failure() instanceof IOException ioFailure) {
                throw ioFailure;
            }
            if (reply.failure() instanceof InterruptedException interrupted) {
                throw interrupted;
            }
            if (reply.failure() instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            return (HttpResponse<T>) new ScriptedResponse(request, reply.statusCode(), reply.body());
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler,
                HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NORMAL;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            try {
                return SSLContext.getDefault();
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        @Override
        public SSLParameters sslParameters() {
            return new SSLParameters();
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public Version version() {
            return Version.HTTP_1_1;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }

        private record ScriptedReply(int statusCode, InputStream body, Throwable failure) {
        }

        private record ScriptedResponse(HttpRequest request, int statusCode, InputStream body)
                implements HttpResponse<InputStream> {

            @Override
            public HttpHeaders headers() {
                return HttpHeaders.of(Map.of(), (name, value) -> true);
            }

            @Override
            public Optional<HttpResponse<InputStream>> previousResponse() {
                return Optional.empty();
            }

            @Override
            public Optional<SSLSession> sslSession() {
                return Optional.empty();
            }

            @Override
            public URI uri() {
                return request.uri();
            }

            @Override
            public Version version() {
                return Version.HTTP_1_1;
            }
        }
    }
}
