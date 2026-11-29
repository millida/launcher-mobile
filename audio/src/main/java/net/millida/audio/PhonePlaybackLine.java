package net.millida.audio;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCapabilities;

/**
 * The speaker through one streaming source in the game's own OpenAL context.
 *
 * A second OpenAL device would mean a second output stream of the phone next to the game's;
 * a source in the game's context plays through the device the game already holds, at the
 * game's master volume. The source is relative to the listener and does not fade with
 * distance, so the player's position in the world does not move the voices.
 * When the game rebuilds its sound engine (a new device in the settings, a resource reload)
 * the context changes and the source is made again in the new one.
 */
final class PhonePlaybackLine extends PhoneLine implements SourceDataLine {

    /** Buffers in flight. The byte budget (the line's buffer size) limits the delay, not this. */
    private static final int BUFFERS = 32;

    private long context;
    private ALCapabilities caps;
    private int source;
    private final ArrayDeque<Integer> free = new ArrayDeque<>();
    private final Map<Integer, Integer> queued = new HashMap<>();
    private int queuedBytes;
    private ByteBuffer chunk;

    PhonePlaybackLine(PhoneMixer device, DataLine.Info info) {
        super(device, info);
    }

    @Override
    AudioFormat defaultFormat() {
        return PhoneMixer.pcm16(48_000f, 2);
    }

    @Override
    void openDevice() throws LineUnavailableException {
        if (!attach()) throw new LineUnavailableException("the game has no OpenAL sound yet");
        chunk = ByteBuffer.allocateDirect(bufferSize);
    }

    /** Makes the source in the game's current context; false while the game has none. */
    private boolean attach() {
        long current = ALC10.alcGetCurrentContext();
        if (current == 0) return false;
        if (current == context && source != 0) {
            AL.setCurrentThread(caps);
            return true;
        }
        // The old source died with its context: nothing of it is deleted.
        source = 0;
        free.clear();
        queued.clear();
        queuedBytes = 0;
        context = current;
        caps = capabilitiesOf(current);
        AL.setCurrentThread(caps);
        // The error state belongs to the context, and the game's own calls may have left one in it.
        AL10.alGetError();
        source = AL10.alGenSources();
        AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
        AL10.alSource3f(source, AL10.AL_POSITION, 0f, 0f, 0f);
        AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0f);
        for (int i = 0; i < BUFFERS; i++) free.add(AL10.alGenBuffers());
        if (AL10.alGetError() != AL10.AL_NO_ERROR) {
            source = 0;
            return false;
        }
        return true;
    }

    /**
     * The game's own capabilities when it shares our copy of LWJGL; otherwise (a mod loader
     * that loads its own copy) capabilities made for the same context.
     */
    private static ALCapabilities capabilitiesOf(long context) {
        try {
            return AL.getCapabilities();
        } catch (IllegalStateException none) {
            return AL.createCapabilities(ALC.createCapabilities(ALC10.alcGetContextsDevice(context)));
        }
    }

    @Override
    void closeDevice() {
        if (source != 0 && context == ALC10.alcGetCurrentContext()) {
            AL.setCurrentThread(caps);
            AL10.alSourceStop(source);
            reclaim();
            AL10.alDeleteSources(source);
            for (int buffer : free) AL10.alDeleteBuffers(buffer);
            for (int buffer : queued.keySet()) AL10.alDeleteBuffers(buffer);
        }
        source = 0;
        context = 0;
        free.clear();
        queued.clear();
        queuedBytes = 0;
        AL.setCurrentThread(null);
    }

    @Override
    void startDevice() {
    }

    @Override
    void stopDevice() {
        if (source != 0 && attach()) AL10.alSourcePause(source);
    }

    /** Buffers the source has played go back to the free list. */
    private void reclaim() {
        int done = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
        for (int i = 0; i < done; i++) {
            int buffer = AL10.alSourceUnqueueBuffers(source);
            Integer bytes = queued.remove(buffer);
            if (bytes != null) queuedBytes -= bytes;
            free.add(buffer);
        }
    }

    /**
     * Blocks while the bytes already queued fill the line's buffer, like a sound card does, so
     * the voice chat's own pacing keeps working. A chunk that finds no sound engine is dropped.
     */
    @Override
    public int write(byte[] b, int off, int len) {
        int left = wholeFrames(len);
        int written = 0;
        int frame = getFormat().getFrameSize();
        while (left > 0 && open && !Thread.currentThread().isInterrupted()) {
            synchronized (this) {
                if (!open) break;
                if (!attach()) {
                    // No sound engine right now: the samples have nowhere to go.
                    written += left;
                    frames += left / frame;
                    break;
                }
                reclaim();
                int part = Math.min(left, chunk.capacity());
                if (!free.isEmpty() && queuedBytes + part <= Math.max(bufferSize, part)) {
                    int buffer = free.poll();
                    chunk.clear();
                    chunk.put(b, off + written, part).flip();
                    AL10.alBufferData(buffer, getFormat().getChannels() == 1 ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16,
                            chunk, (int) getFormat().getSampleRate());
                    AL10.alSourceQueueBuffers(source, buffer);
                    queued.put(buffer, part);
                    queuedBytes += part;
                    // An empty queue stops the source: it starts again with the next chunk.
                    if (running && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) AL10.alSourcePlay(source);
                    written += part;
                    left -= part;
                    frames += part / frame;
                    continue;
                }
            }
            pause();
        }
        return written;
    }

    @Override
    public synchronized int available() {
        if (!open) return 0;
        if (source != 0 && attach()) reclaim();
        return Math.max(0, bufferSize - queuedBytes);
    }

    @Override
    public void drain() {
        while (open && running && !Thread.currentThread().isInterrupted()) {
            synchronized (this) {
                if (source == 0 || !attach()) return;
                reclaim();
                if (queued.isEmpty()) return;
            }
            pause();
        }
    }

    @Override
    public synchronized void flush() {
        if (source == 0 || !attach()) return;
        AL10.alSourceStop(source);
        reclaim();
        if (running && !queued.isEmpty()) AL10.alSourcePlay(source);
    }
}
