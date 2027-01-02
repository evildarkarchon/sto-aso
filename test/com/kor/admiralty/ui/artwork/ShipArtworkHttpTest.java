/*
 * Copyright (C) 2026 Dave Kor
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.kor.admiralty.ui.artwork;

import com.kor.admiralty.beans.Ship;
import com.kor.admiralty.beans.SpecialAbility;
import com.kor.admiralty.beans.StarshipTrait;
import com.kor.admiralty.enums.Rarity;
import com.kor.admiralty.enums.Role;
import com.kor.admiralty.enums.ShipFaction;
import com.kor.admiralty.enums.Tier;
import com.kor.admiralty.io.GameData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises production HTTP validation through headless ShipArtworkCore. */
class ShipArtworkHttpTest {
    @TempDir Path directory;

    /** A valid fixed-source PNG must replace fallback pixels and notify the update listener. */
    @Test
    void successfulPngReplacesFallback() throws Exception {
        var http = new ScriptedArtworkHttpClient();
        http.enqueue(200, Map.of("Content-Type", List.of("image/png")), png(64, 64));
        Ship ship = ship();
        AtomicReference<BufferedImage> delivered = new AtomicReference<>();
        try (var core = new ShipArtworkCore(directory, GameData.builder().ships(List.of(ship)).build(),
                List.of(), ShipArtworkHttpTest::resource, http)) {
            core.setPixelUpdateListener((updated, pixels) -> delivered.set(pixels));
            BufferedImage specific = core.specificArtwork(ship);
            assertEquals(0xFFFF00FF, pixel(specific));
            assertEquals(0xFFFF00FF, pixel(delivered.get()));
            assertEquals("https://github.com/intrinsical/sto-aso/raw/master/icons/http_fixture.png",
                    http.requests.getFirst().uri().toString());
            assertEquals(Duration.ofSeconds(15), http.requests.getFirst().timeout().orElseThrow());
        }
    }

    /** Approved HTTPS redirects preserve image replacement and retain bounded request policy. */
    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    void approvedRedirectsReachSpecificArtwork(int status) throws Exception {
        var http = new ScriptedArtworkHttpClient();
        http.enqueue(status, Map.of("Location", List.of(
                "https://raw.githubusercontent.com/intrinsical/sto-aso/master/icons/http_fixture.png")), new byte[0]);
        http.enqueue(302, Map.of("Location", List.of("other.png")), new byte[0]);
        http.enqueue(200, Map.of("Content-Type", List.of("image/png; charset=binary")), png(2048, 2048));
        Ship ship = ship();
        try (var core = new ShipArtworkCore(directory, GameData.builder().ships(List.of(ship)).build(),
                List.of(), ShipArtworkHttpTest::resource, http)) {
            assertEquals(0xFFFF00FF, pixel(core.specificArtwork(ship)));
            assertEquals(3, http.requests.size());
            assertEquals("https://raw.githubusercontent.com/intrinsical/sto-aso/master/icons/other.png",
                    http.requests.getLast().uri().toString());
        }
    }

    /** Rejected wire data must retain fallback, enter backoff, and recover on explicit refresh. */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"status", "type", "missing-type", "oversize",
            "declared-oversize", "length-mismatch", "invalid-length", "garbage", "truncated", "truncated-zlib",
            "bad-zlib-checksum", "crc", "wide", "tall", "zero-width", "negative-height", "encoding",
            "connect-timeout", "request-timeout", "cancelled", "io", "redirect-http", "redirect-host",
            "redirect-port", "redirect-user", "redirect-malformed", "redirect-missing", "redirect-loop"})
    void rejectedResponsesUseFallbackAndRetry(String category) throws Exception {
        var http = new ScriptedArtworkHttpClient();
        byte[] bytes = png(64, 64);
        var headers = new HashMap<String, List<String>>();
        headers.put("Content-Type", List.of("image/png"));
        int status = 200;
        switch (category) {
            case "status" -> status = 404;
            case "type" -> headers.put("Content-Type", List.of("text/html"));
            case "missing-type" -> headers.clear();
            case "oversize" -> bytes = paddedPng(bytes, 2 * 1024 * 1024 + 1);
            case "declared-oversize" -> headers.put("Content-Length", List.of("2097153"));
            case "length-mismatch" -> headers.put("Content-Length", List.of("1"));
            case "invalid-length" -> headers.put("Content-Length", List.of("bad"));
            case "garbage" -> bytes = new byte[]{1, 2, 3};
            case "truncated" -> bytes = Arrays.copyOf(bytes, bytes.length - 12);
            case "truncated-zlib" -> bytes = brokenZlib(bytes, true);
            case "bad-zlib-checksum" -> bytes = brokenZlib(bytes, false);
            case "crc" -> bytes[29] ^= 1;
            case "wide" -> bytes = png(2049, 1);
            case "tall" -> bytes = png(1, 2049);
            case "zero-width" -> bytes = dimensions(bytes, 0, 64);
            case "negative-height" -> bytes = dimensions(bytes, 64, -1);
            case "encoding" -> headers.put("Content-Encoding", List.of("gzip"));
            case "connect-timeout" -> http.fail(new HttpConnectTimeoutException("scripted"));
            case "request-timeout" -> http.fail(new HttpTimeoutException("scripted"));
            case "cancelled" -> http.fail(new CancellationException());
            case "io" -> http.fail(new IOException("scripted"));
            default -> {
                status = 302;
                String location = switch (category) {
                    case "redirect-http" -> "http://raw.githubusercontent.com/file.png";
                    case "redirect-host" -> "https://github.com.attacker.example/file.png";
                    case "redirect-port" -> "https://github.com:444/file.png";
                    case "redirect-user" -> "https://user@github.com/file.png";
                    case "redirect-malformed" -> "https://[broken";
                    case "redirect-loop" -> "https://github.com/intrinsical/sto-aso/raw/master/icons/http_fixture.png";
                    default -> "";
                };
                if (!location.isEmpty()) headers.put("Location", List.of(location));
            }
        }
        if (!List.of("connect-timeout", "request-timeout", "cancelled", "io").contains(category)) {
            http.enqueue(status, headers, bytes);
        }
        Ship ship = ship();
        try (var core = new ShipArtworkCore(directory, GameData.builder().ships(List.of(ship)).build(),
                List.of(), ShipArtworkHttpTest::resource, http)) {
            int fallback = pixel(core.genericArtwork(ship));
            assertEquals(fallback, pixel(core.specificArtwork(ship)));
            if (category.equals("oversize")) {
                assertEquals(1, http.cancelledBodies, "Oversized streaming responses must be cancelled");
                assertTrue(http.bytesDelivered <= 2097158, "Stop at the first chunk crossing two MiB");
            }
            if (category.startsWith("redirect-")) {
                assertEquals(1, http.requests.size(), "Reject untrusted targets before issuing a request");
            }
            int attempts = http.requests.size();
            core.specificArtwork(ship);
            assertEquals(attempts, http.requests.size(), "Failure must activate backoff");
            http.enqueue(200, Map.of("Content-Type", List.of("image/png")), png(64, 64));
            core.refreshOnline(List.of(ship));
            assertEquals(0xFFFF00FF, pixel(core.currentSpecificPixels(ship)));
        }
    }

    /** The byte ceiling is inclusive, independently of the dimension ceiling. */
    @Test
    void exactlyTwoMebibytesIsAccepted() throws Exception {
        var http = new ScriptedArtworkHttpClient();
        http.enqueue(200, Map.of("Content-Type", List.of("image/png"),
                "Content-Length", List.of("2097152")), paddedPng(png(64, 64), 2097152));
        Ship ship = ship();
        try (var core = new ShipArtworkCore(directory, GameData.builder().ships(List.of(ship)).build(),
                List.of(), ShipArtworkHttpTest::resource, http)) {
            assertEquals(0xFFFF00FF, pixel(core.specificArtwork(ship)));
        }
    }

    /** Keeps PNG framing valid while corrupting only the compressed stream's ending. */
    private static byte[] brokenZlib(byte[] png, boolean truncate) {
        int offset = 8;
        while (ByteBuffer.wrap(png).getInt(offset + 4) != 0x49444154) {
            offset += ByteBuffer.wrap(png).getInt(offset) + 12;
        }
        int length = ByteBuffer.wrap(png).getInt(offset);
        byte[] result = png.clone();
        if (truncate) {
            result = new byte[png.length - 1];
            System.arraycopy(png, 0, result, 0, offset + 8 + length - 1);
            System.arraycopy(png, offset + 8 + length, result, offset + 8 + length - 1,
                    png.length - offset - 8 - length);
            length--;
            ByteBuffer.wrap(result).putInt(offset, length);
        } else {
            result[offset + 8 + length - 1] ^= 1;
        }
        var crc = new CRC32();
        crc.update(result, offset + 4, length + 4);
        ByteBuffer.wrap(result).putInt(offset + length + 8, (int) crc.getValue());
        return result;
    }

    /** Inserts a valid private ancillary chunk so byte-limit fixtures remain decodable PNGs. */
    private static byte[] paddedPng(byte[] png, int size) {
        byte[] result = new byte[size];
        int offset = png.length - 12;
        int padding = size - png.length - 12;
        System.arraycopy(png, 0, result, 0, offset);
        ByteBuffer.wrap(result).putInt(offset, padding).putInt(offset + 4, 0x72614e64);
        var crc = new CRC32();
        crc.update(result, offset + 4, padding + 4);
        ByteBuffer.wrap(result).putInt(offset + padding + 8, (int) crc.getValue());
        System.arraycopy(png, offset, result, size - 12, 12);
        return result;
    }

    /** Rewrites IHDR with a valid checksum so dimension rejection is independent of corruption. */
    private static byte[] dimensions(byte[] bytes, int width, int height) {
        ByteBuffer.wrap(bytes).putInt(16, width).putInt(20, height);
        var crc = new CRC32();
        crc.update(bytes, 12, 17);
        ByteBuffer.wrap(bytes).putInt(29, (int) crc.getValue());
        return bytes;
    }

    /** Creates canonical facts with no bundled image. */
    private static Ship ship() {
        return new Ship(ShipFaction.Federation, Tier.Tier1, Rarity.Common, Role.None,
                "http fixture", 0, 0, 0, SpecialAbility.none(), StarshipTrait.none());
    }

    private static InputStream resource(String name) {
        return ShipArtworkHttpTest.class.getResourceAsStream("/com/kor/admiralty/ui/resources/" + name);
    }

    /** Encodes recognizable real PNG bytes to exercise the production decoder. */
    private static byte[] png(int width, int height) throws Exception {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.MAGENTA);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private static int pixel(BufferedImage image) {
        assertNotNull(image);
        return image.getRGB(32, 32);
    }
}
