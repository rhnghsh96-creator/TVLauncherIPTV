package com.gathin.tvhome;

import android.content.Context;
import android.os.Looper;

import androidx.media3.common.Format;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.Clock;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.MediaClock;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.RendererConfiguration;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.exoplayer.text.TextOutput;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Subtitle timing: subtitles shown later (+) or earlier (−) than the stream says, for a film whose subtitles are
 * out of step with the voices. The player's own subtitle renderer is handed a clock moved by the delay, so it
 * picks the words for "a moment ago" (later) or "a moment from now" (earlier). That one change works the same for
 * subtitles inside the stream and for a downloaded OpenSubtitles file, because both go through that renderer;
 * earlier works because the renderer reads subtitles from the buffer, which runs well ahead of the picture.
 */
final class SubDelay {
    static final int STEP_MS = 250, MAX_MS = 10_000;

    private SubDelay() {
    }

    /** The delay after one press: `dir` is +1 (later) or −1 (earlier), kept within ±10 seconds. */
    static int step(int ms, int dir) {
        return Math.max(-MAX_MS, Math.min(MAX_MS, ms + Integer.signum(dir) * STEP_MS));
    }

    /** A kept delay, within ±10 seconds and on the quarter-second steps the row moves in. */
    static int clamp(int ms) {
        return Math.max(-MAX_MS, Math.min(MAX_MS, Math.round(ms / (float) STEP_MS) * STEP_MS));
    }

    /** "0.0 s", "+1.25 s later", "−0.5 s earlier": what the options row shows. */
    static String label(int ms) {
        if (ms == 0) return "0.0 s";
        float s = Math.abs(ms) / 1000f;
        String n = ms % 500 == 0 ? String.format(Locale.US, "%.1f", s) : String.format(Locale.US, "%.2f", s);
        return (ms > 0 ? "+" + n + " s later" : "−" + n + " s earlier");
    }

    /** The position the subtitle renderer is given: behind the picture for later, ahead of it for earlier. */
    static long shifted(long positionUs, int ms) {
        return positionUs - ms * 1000L;
    }

    /**
     * The usual renderers, with the subtitle renderer reading its time through `delayMs` (set on the main thread).
     * The sound goes through an audio sink built from the context, so it follows what the TV or AV receiver says it
     * takes over HDMI (and follows it again when that changes): Dolby Digital, Dolby Digital Plus, Atmos in DD+, AC-4
     * and DTS go out untouched where it takes them, and are decoded to PCM where it does not. If a decoder fails to
     * start, the next one that can play the stream is tried (decoder fallback).
     */
    static DefaultRenderersFactory renderers(Context context, final AtomicInteger delayMs) {
        return new DefaultRenderersFactory(context) {
            @Override
            protected AudioSink buildAudioSink(Context c, boolean floatOutput, boolean playbackParams) {
                return new DefaultAudioSink.Builder(c)
                        .setEnableFloatOutput(floatOutput)
                        .setEnableAudioTrackPlaybackParams(playbackParams)
                        .build();
            }

            @Override
            protected void buildTextRenderers(Context c, TextOutput output, Looper looper, int mode, ArrayList<Renderer> out) {
                ArrayList<Renderer> own = new ArrayList<>();
                super.buildTextRenderers(c, output, looper, mode, own);
                for (Renderer r : own) out.add(new Shifted(r, delayMs));
            }
        }.setEnableDecoderFallback(true);
    }

    /** A subtitle renderer passed through unchanged, except for the position it renders at. */
    private static final class Shifted implements Renderer {
        private final Renderer r;
        private final AtomicInteger delayMs;

        Shifted(Renderer r, AtomicInteger delayMs) {
            this.r = r;
            this.delayMs = delayMs;
        }

        @Override
        public void render(long positionUs, long elapsedRealtimeUs) throws ExoPlaybackException {
            r.render(shifted(positionUs, delayMs.get()), elapsedRealtimeUs);
        }

        @Override public String getName() { return r.getName(); }
        @Override public int getTrackType() { return r.getTrackType(); }
        @Override public RendererCapabilities getCapabilities() { return r.getCapabilities(); }
        @Override public void init(int index, PlayerId playerId, Clock clock) { r.init(index, playerId, clock); }
        @Override public MediaClock getMediaClock() { return r.getMediaClock(); }
        @Override public int getState() { return r.getState(); }

        @Override
        public void enable(RendererConfiguration configuration, Format[] formats, SampleStream stream, long positionUs, boolean joining,
                           boolean mayRenderStartOfStream, long startPositionUs, long offsetUs, MediaSource.MediaPeriodId id) throws ExoPlaybackException {
            r.enable(configuration, formats, stream, positionUs, joining, mayRenderStartOfStream, startPositionUs, offsetUs, id);
        }

        @Override public void start() throws ExoPlaybackException { r.start(); }

        @Override
        public void replaceStream(Format[] formats, SampleStream stream, long startPositionUs, long offsetUs, MediaSource.MediaPeriodId id)
                throws ExoPlaybackException {
            r.replaceStream(formats, stream, startPositionUs, offsetUs, id);
        }

        @Override public SampleStream getStream() { return r.getStream(); }
        @Override public boolean hasReadStreamToEnd() { return r.hasReadStreamToEnd(); }
        @Override public long getReadingPositionUs() { return r.getReadingPositionUs(); }
        @Override public long getDurationToProgressUs(long positionUs, long elapsedRealtimeUs) { return r.getDurationToProgressUs(positionUs, elapsedRealtimeUs); }
        @Override public void setCurrentStreamFinal() { r.setCurrentStreamFinal(); }
        @Override public boolean isCurrentStreamFinal() { return r.isCurrentStreamFinal(); }
        @Override public void maybeThrowStreamError() throws IOException { r.maybeThrowStreamError(); }
        @Override public void resetPosition(long positionUs) throws ExoPlaybackException { r.resetPosition(positionUs); }
        @Override public void setPlaybackSpeed(float current, float target) throws ExoPlaybackException { r.setPlaybackSpeed(current, target); }
        @Override public void enableMayRenderStartOfStream() { r.enableMayRenderStartOfStream(); }
        @Override public void setTimeline(Timeline timeline) { r.setTimeline(timeline); }
        @Override public boolean isReady() { return r.isReady(); }
        @Override public boolean isEnded() { return r.isEnded(); }
        @Override public void stop() { r.stop(); }
        @Override public void disable() { r.disable(); }
        @Override public void reset() { r.reset(); }
        @Override public void release() { r.release(); }
        @Override public void handleMessage(int type, Object message) throws ExoPlaybackException { r.handleMessage(type, message); }
    }
}
