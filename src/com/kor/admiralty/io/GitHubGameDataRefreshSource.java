/**
 * Copyright (C) 2026 Dave Kor
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.kor.admiralty.io;

import com.kor.admiralty.Globals;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

/**
 * Reads GameData bytes from the established GitHub HTTPS update location
 * through {@link HttpClient} with bounded connect and request timeouts.
 */
final class GitHubGameDataRefreshSource implements GameDataRefreshSource {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final HttpClient httpClient;
    private final String urlTemplate;

    /**
     * Creates a production source using the lazily initialized default
     * {@link HttpClient} and {@link Globals#URL_UPDATE}.
     */
    GitHubGameDataRefreshSource() {
        this.httpClient = null;
        this.urlTemplate = Globals.URL_UPDATE;
    }

    /**
     * Creates a source backed by a caller-supplied {@link HttpClient} against
     * {@link Globals#URL_UPDATE} for deterministic package tests.
     *
     * @param httpClient HTTP transport used to issue GET requests
     */
    GitHubGameDataRefreshSource(HttpClient httpClient) {
        this(httpClient, Globals.URL_UPDATE);
    }

    /**
     * Creates a source backed by a caller-supplied {@link HttpClient} and URL
     * format template for deterministic loopback tests.
     *
     * @param httpClient  HTTP transport used to issue GET requests
     * @param urlTemplate {@link String#format(String, Object...)} template receiving {@code "data/" + filename}
     */
    GitHubGameDataRefreshSource(HttpClient httpClient, String urlTemplate) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.urlTemplate = Objects.requireNonNull(urlTemplate, "urlTemplate");
    }

    /**
     * Builds the production {@link HttpClient} with explicit 15-second connect
     * timeout and {@link HttpClient.Redirect#NORMAL} policy so GitHub HTTPS
     * redirects to {@code raw.githubusercontent.com} succeed without downgrading
     * to plain HTTP.
     *
     * @return configured HTTP client for GameData Refresh downloads
     */
    static HttpClient createDefaultHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Opens one file beneath the established remote data directory.
     *
     * @param filename module-selected remote filename
     * @return newly opened HTTP 200 response stream
     * @throws IOException if the request fails, times out, is interrupted, or
     *                     returns a non-200 HTTP status
     */
    private InputStream openRemote(String filename) throws IOException {
        URI uri = URI.create(String.format(urlTemplate, "data/" + filename));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = client().send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException(
                    "Interrupted while reading GameData from " + uri);
            failure.initCause(interrupted);
            throw failure;
        }
        int statusCode = response.statusCode();
        if (statusCode != 200) {
            IOException failure = new IOException(
                    "Unexpected HTTP status " + statusCode + " while reading " + uri);
            InputStream body = response.body();
            if (body != null) {
                try {
                    body.close();
                } catch (IOException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw failure;
        }
        return response.body();
    }

    private HttpClient client() {
        return httpClient != null ? httpClient : DefaultHttpClientHolder.INSTANCE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public InputStream openManifest() throws IOException {
        return openRemote(GameDataFiles.HASHES);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public InputStream openGameData(String filename) throws IOException {
        return openRemote(filename);
    }

    /**
     * Lazily initializes the shared production {@link HttpClient} so creating a
     * {@link GameDataRefresh} solely for freshness checks spawns no HTTP threads.
     */
    private static final class DefaultHttpClientHolder {
        private static final HttpClient INSTANCE = createDefaultHttpClient();
    }
}
