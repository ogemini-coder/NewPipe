package org.schabi.newpipe.player.playback;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.upstream.HttpDataSource;

import org.schabi.newpipe.extractor.stream.Stream;
import org.schabi.newpipe.extractor.stream.StreamInfo;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Helpers for recovering from HTTP 403 playback errors caused by expired or IP-bound stream URLs
 * (e.g. YouTube {@code googlevideo.com} URLs after a Wi-Fi/mobile-data switch or cache expiry).
 */
public final class Http403RecoveryHelper {

    public static final int HTTP_FORBIDDEN = 403;
    static final long EXPIRY_SAFETY_MARGIN_MILLIS = TimeUnit.SECONDS.toMillis(60);
    private static final int MAX_CAUSE_DEPTH = 10;

    private Http403RecoveryHelper() {
        // no instances
    }

    /**
     * Returns {@code true} if the given ExoPlayer {@link PlaybackException} was caused by an
     * HTTP 403 Forbidden response.
     *
     * @param error the playback exception to inspect
     * @return whether the error is an HTTP 403 response
     */
    public static boolean isHttp403Error(@Nullable final PlaybackException error) {
        if (error == null || error.errorCode != PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
            return false;
        }
        Throwable cause = error.getCause();
        int depth = 0;
        while (cause != null && depth < MAX_CAUSE_DEPTH) {
            if (cause instanceof HttpDataSource.InvalidResponseCodeException) {
                final HttpDataSource.InvalidResponseCodeException httpError =
                        (HttpDataSource.InvalidResponseCodeException) cause;
                return httpError.responseCode == HTTP_FORBIDDEN;
            }
            cause = cause.getCause();
            depth++;
        }
        return false;
    }

    /**
     * Computes the cache expiration timestamp (epoch millis) for a loaded media source, clamping
     * the default service TTL to the earliest {@code expire} query parameter present in the
     * stream URLs minus a safety margin.
     *
     * @param streamInfo       the resolved stream info
     * @param nowMillis        current epoch time in milliseconds
     * @param defaultTtlMillis default cache TTL in milliseconds for the service
     * @return expiration timestamp in epoch milliseconds
     */
    public static long computeStreamExpirationMillis(@NonNull final StreamInfo streamInfo,
                                                     final long nowMillis,
                                                     final long defaultTtlMillis) {
        final long defaultExpiration = nowMillis + defaultTtlMillis;
        long earliestExpirySeconds = Long.MAX_VALUE;

        earliestExpirySeconds = Math.min(earliestExpirySeconds,
                findEarliestExpirySeconds(streamInfo.getAudioStreams()));
        earliestExpirySeconds = Math.min(earliestExpirySeconds,
                findEarliestExpirySeconds(streamInfo.getVideoStreams()));
        earliestExpirySeconds = Math.min(earliestExpirySeconds,
                findEarliestExpirySeconds(streamInfo.getVideoOnlyStreams()));

        if (earliestExpirySeconds == Long.MAX_VALUE) {
            return defaultExpiration;
        }

        final long streamExpiryMillis = TimeUnit.SECONDS.toMillis(earliestExpirySeconds)
                - EXPIRY_SAFETY_MARGIN_MILLIS;
        return Math.min(defaultExpiration, Math.max(nowMillis, streamExpiryMillis));
    }

    private static long findEarliestExpirySeconds(@Nullable final List<? extends Stream> streams) {
        if (streams == null || streams.isEmpty()) {
            return Long.MAX_VALUE;
        }
        long earliest = Long.MAX_VALUE;
        for (final Stream stream : streams) {
            if (stream == null || !stream.isUrl()) {
                continue;
            }
            final long expiry = parseExpireQueryParam(stream.getContent());
            if (expiry > 0 && expiry < earliest) {
                earliest = expiry;
            }
        }
        return earliest;
    }

    static long parseExpireQueryParam(@Nullable final String url) {
        if (url == null || url.isEmpty()) {
            return -1L;
        }
        final String query;
        try {
            query = new URI(url).getRawQuery();
        } catch (final URISyntaxException e) {
            return -1L;
        }
        if (query == null || query.isEmpty()) {
            return -1L;
        }
        for (final String pair : query.split("&")) {
            final int eq = pair.indexOf('=');
            if (eq > 0 && "expire".equals(pair.substring(0, eq))) {
                try {
                    return Long.parseLong(pair.substring(eq + 1));
                } catch (final NumberFormatException e) {
                    return -1L;
                }
            }
        }
        return -1L;
    }

    /**
     * Tracks whether a 403 cache-invalidation recovery has already been attempted for the current
     * playback item, preventing infinite reload loops if the stream genuinely returns 403.
     */
    public static final class RecoveryTracker {
        @Nullable
        private String lastRecoveredUrl;

        /**
         * Attempts to claim a single 403 recovery for {@code itemUrl}.
         *
         * @param itemUrl the queue item URL
         * @return {@code true} if recovery should proceed, {@code false} if already attempted
         */
        public boolean tryClaimRecovery(@Nullable final String itemUrl) {
            if (itemUrl == null || itemUrl.isEmpty()) {
                return false;
            }
            if (itemUrl.equals(lastRecoveredUrl)) {
                return false;
            }
            lastRecoveredUrl = itemUrl;
            return true;
        }

        /**
         * Resets the recovery guard (call once playback reaches {@code STATE_READY} or stops).
         */
        public void reset() {
            lastRecoveredUrl = null;
        }
    }
}
