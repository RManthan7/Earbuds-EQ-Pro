package com.neogamerz.eq;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.content.Context;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;

public class StereoMixerPlayer {
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread worker;

    public void playUri(Context context, Uri uri) {
        stop();
        running.set(true);
        worker = new Thread(() -> decodeAndPlay(context, uri), "StereoMixerThread");
        worker.start();
    }

    public void stop() {
        running.set(false);
        if (worker != null) {
            try {
                worker.join(400);
            } catch (InterruptedException ignored) {
            }
            worker = null;
        }
    }

    private void decodeAndPlay(Context context, Uri uri) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        AudioTrack track = null;

        try {
            extractor.setDataSource(context, uri, null);
            int trackIndex = -1;
            MediaFormat format = null;

            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIndex = i;
                    format = f;
                    break;
                }
            }
            if (trackIndex < 0 || format == null)
                return;

            extractor.selectTrack(trackIndex);
            int sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            String mime = format.getString(MediaFormat.KEY_MIME);

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            int minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);

            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuf, sampleRate * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();

            track.play();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean sawInputEOS = false;

            while (running.get()) {
                if (!sawInputEOS) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        int size = extractor.readSampleData(inBuf, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            sawInputEOS = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }

                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if (outBuf != null && info.size > 0) {
                        byte[] pcm = new byte[info.size];
                        outBuf.get(pcm);
                        byte[] mixed = mixStereo(pcm, channels);
                        track.write(mixed, 0, mixed.length);
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0)
                        break;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                if (track != null) {
                    track.stop();
                    track.release();
                }
            } catch (Exception ignored) {
            }
            try {
                if (codec != null) {
                    codec.stop();
                    codec.release();
                }
            } catch (Exception ignored) {
            }
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }
    }

    private byte[] mixStereo(byte[] input, int srcChannels) {
        float lGain = AudioService.leftBalance;
        float rGain = AudioService.rightBalance;
        String mode = AudioService.channelMode;

        ShortBufferReader reader = new ShortBufferReader(input);
        int frameCount = (srcChannels >= 2) ? (reader.length / 2) : reader.length;
        byte[] out = new byte[frameCount * 4];
        ByteBuffer bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);

        for (int i = 0; i < frameCount; i++) {
            float l, r;
            if (srcChannels >= 2) {
                l = reader.next() / 32768f;
                r = reader.next() / 32768f;
            } else {
                float m = reader.next() / 32768f;
                l = m;
                r = m;
            }

            if ("reverse".equals(mode)) {
                float tmp = l;
                l = r;
                r = tmp;
            } else if ("mono".equals(mode)) {
                float mono = (l + r) * 0.5f;
                l = mono;
                r = mono;
            }

            short outL = clampShort(l * lGain * 32767f);
            short outR = clampShort(r * rGain * 32767f);
            bb.putShort(outL);
            bb.putShort(outR);
        }
        return out;
    }

    private static short clampShort(float v) {
        if (v > 32767f)
            return 32767;
        if (v < -32768f)
            return -32768;
        return (short) v;
    }

    private static class ShortBufferReader {
        private final ByteBuffer bb;
        private final int length;

        ShortBufferReader(byte[] data) {
            this.bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            this.length = data.length / 2;
        }

        short next() {
            return bb.getShort();
        }
    }
}
