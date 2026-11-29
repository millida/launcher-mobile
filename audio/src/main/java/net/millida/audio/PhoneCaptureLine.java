package net.millida.audio;

import java.nio.ByteBuffer;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;

/**
 * The microphone through an OpenAL capture device. OpenAL Soft of the runtime records through
 * the phone's own audio stack, and the app holds RECORD_AUDIO for it: without the permission
 * the device does not open and the voice chat reads an unavailable microphone, as before.
 */
final class PhoneCaptureLine extends PhoneLine implements TargetDataLine {

    private long handle;
    private ByteBuffer chunk;

    PhoneCaptureLine(PhoneMixer device, DataLine.Info info) {
        super(device, info);
    }

    @Override
    AudioFormat defaultFormat() {
        return PhoneMixer.pcm16(48_000f, 1);
    }

    @Override
    void openDevice() throws LineUnavailableException {
        int frame = format.getFrameSize();
        // OpenAL keeps its own ring of samples: half a second, so a late reader loses nothing.
        int ring = Math.max(bufferSize / frame, (int) (format.getSampleRate() / 2));
        handle = ALC11.alcCaptureOpenDevice((CharSequence) null, (int) format.getSampleRate(), AL10.AL_FORMAT_MONO16, ring);
        if (handle == 0) throw new LineUnavailableException("OpenAL did not open the microphone (is the microphone allowed for Millida?)");
        chunk = ByteBuffer.allocateDirect(bufferSize);
    }

    @Override
    void closeDevice() {
        long device = handle;
        handle = 0;
        if (device != 0) {
            ALC11.alcCaptureStop(device);
            ALC11.alcCaptureCloseDevice(device);
        }
    }

    @Override
    void startDevice() {
        if (handle != 0) ALC11.alcCaptureStart(handle);
    }

    @Override
    void stopDevice() {
        if (handle != 0) ALC11.alcCaptureStop(handle);
    }

    /** Waits for the asked bytes like a sound card does; stops early on stop, close or interrupt. */
    @Override
    public int read(byte[] b, int off, int len) {
        int want = wholeFrames(len);
        int frame = getFormat().getFrameSize();
        int done = 0;
        while (done < want && running && !Thread.currentThread().isInterrupted()) {
            int got;
            synchronized (this) {
                if (handle == 0) break;
                int ready = ALC10.alcGetInteger(handle, ALC11.ALC_CAPTURE_SAMPLES);
                int take = Math.min(ready, Math.min(want - done, chunk.capacity()) / frame);
                if (take > 0) {
                    chunk.clear();
                    ALC11.alcCaptureSamples(handle, chunk, take);
                    got = take * frame;
                    chunk.limit(got);
                    chunk.get(b, off + done, got);
                } else {
                    got = 0;
                }
            }
            if (got > 0) {
                done += got;
                frames += got / frame;
            } else {
                pause();
            }
        }
        return done;
    }

    @Override
    public synchronized int available() {
        if (handle == 0) return 0;
        return Math.min(ALC10.alcGetInteger(handle, ALC11.ALC_CAPTURE_SAMPLES) * getFormat().getFrameSize(), bufferSize);
    }

    /** Throws away what was recorded and not read yet. */
    @Override
    public synchronized void flush() {
        if (handle == 0 || chunk == null) return;
        int frame = getFormat().getFrameSize();
        int ready = ALC10.alcGetInteger(handle, ALC11.ALC_CAPTURE_SAMPLES);
        while (ready > 0) {
            int take = Math.min(ready, chunk.capacity() / frame);
            chunk.clear();
            ALC11.alcCaptureSamples(handle, chunk, take);
            ready -= take;
        }
    }

    @Override
    public void drain() {
        while (running && available() > 0 && !Thread.currentThread().isInterrupted()) pause();
    }
}
