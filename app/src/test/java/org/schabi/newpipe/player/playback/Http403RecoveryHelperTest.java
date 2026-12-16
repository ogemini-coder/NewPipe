package org.schabi.newpipe.player.playback;

import android.net.Uri;

import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource;

import org.junit.Test;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Http403RecoveryHelperTest {

    private static final class TestPlaybackException extends PlaybackException {
        TestPlaybackException(final String message,
                              final Throwable cause,
                              final int errorCode) {
            super(message, cause, errorCode, 0L);
        }
    }

    private static HttpDataSource.InvalidResponseCodeException httpError(final int code) {
        final DataSpec spec = new DataSpec(Uri.EMPTY);
        return new HttpDataSource.InvalidResponseCodeException(
                code, "HTTP " + code, null, Collections.emptyMap(), spec, new byte[0]);
    }

    @Test
    public void detectsDirectAndNestedHttp403() {
        final PlaybackException direct403 = new TestPlaybackException(
                "403", httpError(403), PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS);
        assertTrue(Http403RecoveryHelper.isHttp403Error(direct403));

        final PlaybackException nested403 = new TestPlaybackException(
                "403", new IOException(httpError(403)),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS);
        assertTrue(Http403RecoveryHelper.isHttp403Error(nested403));
    }

    @Test
    public void rejectsNon403Errors() {
        assertFalse(Http403RecoveryHelper.isHttp403Error(null));

        final PlaybackException http404 = new TestPlaybackException(
                "404", httpError(404), PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS);
        assertFalse(Http403RecoveryHelper.isHttp403Error(http404));

        final PlaybackException networkErr = new TestPlaybackException(
                "net", httpError(403),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED);
        assertFalse(Http403RecoveryHelper.isHttp403Error(networkErr));
    }

    @Test
    public void recoveryTrackerAllowsOneRetryUntilReset() {
        final Http403RecoveryHelper.RecoveryTracker tracker =
                new Http403RecoveryHelper.RecoveryTracker();
        final String urlA = "https://www.youtube.com/watch?v=aaaaaaaaaaa";
        final String urlB = "https://www.youtube.com/watch?v=bbbbbbbbbbb";

        assertFalse(tracker.tryClaimRecovery(null));
        assertFalse(tracker.tryClaimRecovery(""));
        assertTrue(tracker.tryClaimRecovery(urlA));
        assertFalse(tracker.tryClaimRecovery(urlA));
        tracker.reset();
        assertTrue(tracker.tryClaimRecovery(urlA));
        assertTrue(tracker.tryClaimRecovery(urlB));
        assertFalse(tracker.tryClaimRecovery(urlB));
    }

    @Test
    public void clampsExpirationToStreamExpireMinusSafetyMargin() {
        final long nowMillis = 1_700_000_000_000L;
        final long defaultTtl = TimeUnit.HOURS.toMillis(1);
        final long expireIn10MinSec = TimeUnit.MILLISECONDS.toSeconds(nowMillis) + 600L;

        final StreamInfo info = new StreamInfo(0, "https://www.youtube.com/watch?v=test",
                "https://www.youtube.com/watch?v=test", StreamType.VIDEO_STREAM,
                "test", "Test", 0);
        final AudioStream audio = new AudioStream.Builder()
                .setId("140")
                .setContent("https://rr1.googlevideo.com/videoplayback?expire="
                        + expireIn10MinSec + "&ip=203.0.113.1", true)
                .setMediaFormat(MediaFormat.M4A)
                .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                .setAverageBitrate(128)
                .build();
        info.setAudioStreams(Collections.singletonList(audio));

        final long expected = TimeUnit.SECONDS.toMillis(expireIn10MinSec)
                - Http403RecoveryHelper.EXPIRY_SAFETY_MARGIN_MILLIS;
        assertEquals(expected, Http403RecoveryHelper.computeStreamExpirationMillis(
                info, nowMillis, defaultTtl));
    }

    @Test
    public void keepsDefaultTtlWhenStreamExpiresLaterOrHasNoExpire() {
        final long nowMillis = 1_700_000_000_000L;
        final long defaultTtl = TimeUnit.HOURS.toMillis(1);
        final long expireIn6HoursSec = TimeUnit.MILLISECONDS.toSeconds(nowMillis) + 21_600L;

        final StreamInfo info = new StreamInfo(0, "https://www.youtube.com/watch?v=test",
                "https://www.youtube.com/watch?v=test", StreamType.VIDEO_STREAM,
                "test", "Test", 0);
        final AudioStream audio = new AudioStream.Builder()
                .setId("140")
                .setContent("https://rr1.googlevideo.com/videoplayback?expire="
                        + expireIn6HoursSec + "&ip=203.0.113.1", true)
                .setMediaFormat(MediaFormat.M4A)
                .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                .setAverageBitrate(128)
                .build();
        info.setAudioStreams(Collections.singletonList(audio));

        assertEquals(nowMillis + defaultTtl, Http403RecoveryHelper.computeStreamExpirationMillis(
                info, nowMillis, defaultTtl));

        info.setAudioStreams(Collections.emptyList());
        assertEquals(nowMillis + defaultTtl, Http403RecoveryHelper.computeStreamExpirationMillis(
                info, nowMillis, defaultTtl));
    }
}
