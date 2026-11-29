package net.millida.audio;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Control;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineListener;
import javax.sound.sampled.LineUnavailableException;

/** What a capture and a playback line share: format, state, position and listeners. */
abstract class PhoneLine implements DataLine {

    /** Sleep while waiting for OpenAL to take or give samples; a voice frame is 20 ms. */
    static final long WAIT_MS = 2;

    final PhoneMixer device;
    private final DataLine.Info info;
    private final List<LineListener> listeners = new CopyOnWriteArrayList<>();

    AudioFormat format;
    int bufferSize = AudioSystem.NOT_SPECIFIED;
    volatile boolean open;
    volatile boolean running;
    volatile long frames;

    PhoneLine(PhoneMixer device, DataLine.Info info) {
        this.device = device;
        this.info = info;
    }

    /** The format a line opens with when the caller names none. */
    abstract AudioFormat defaultFormat();

    /** Opens the OpenAL part. Called once, under the line's lock. */
    abstract void openDevice() throws LineUnavailableException;

    abstract void closeDevice();

    abstract void startDevice();

    abstract void stopDevice();

    public final void open(AudioFormat format, int bufferSize) throws LineUnavailableException {
        synchronized (this) {
            if (open) return;
            if (!device.takes(format)) throw new IllegalArgumentException(device.getMixerInfo().getName() + " cannot open " + format);
            this.format = format;
            // A tenth of a second unless asked for more: a voice line wants little delay.
            int minimum = format.getFrameSize() * Math.max(1, (int) (format.getSampleRate() / 10));
            this.bufferSize = Math.max(bufferSize, minimum) / format.getFrameSize() * format.getFrameSize();
            try {
                openDevice();
            } catch (LineUnavailableException e) {
                throw e;
            } catch (Throwable e) {
                // No LWJGL OpenAL in this game, or the native library refused: the caller reads an unavailable line.
                LineUnavailableException refused = new LineUnavailableException(device.getMixerInfo().getName() + ": " + e);
                refused.initCause(e);
                throw refused;
            }
            open = true;
            frames = 0;
        }
        tell(LineEvent.Type.OPEN);
    }

    public final void open(AudioFormat format) throws LineUnavailableException {
        open(format, AudioSystem.NOT_SPECIFIED);
    }

    @Override
    public final void open() throws LineUnavailableException {
        open(defaultFormat(), AudioSystem.NOT_SPECIFIED);
    }

    @Override
    public final void close() {
        synchronized (this) {
            if (!open) return;
            running = false;
            open = false;
            try {
                closeDevice();
            } catch (Throwable ignored) {
                // A device already gone with the game's sound engine has nothing left to close.
            }
        }
        tell(LineEvent.Type.CLOSE);
    }

    @Override
    public final void start() {
        synchronized (this) {
            if (!open || running) return;
            startDevice();
            running = true;
        }
        tell(LineEvent.Type.START);
    }

    @Override
    public final void stop() {
        synchronized (this) {
            if (!open || !running) return;
            running = false;
            stopDevice();
        }
        tell(LineEvent.Type.STOP);
    }

    @Override
    public final boolean isOpen() {
        return open;
    }

    @Override
    public final boolean isRunning() {
        return running;
    }

    @Override
    public final boolean isActive() {
        return running;
    }

    @Override
    public final AudioFormat getFormat() {
        return format != null ? format : defaultFormat();
    }

    @Override
    public final int getBufferSize() {
        return bufferSize;
    }

    @Override
    public final int getFramePosition() {
        return (int) frames;
    }

    @Override
    public final long getLongFramePosition() {
        return frames;
    }

    @Override
    public final long getMicrosecondPosition() {
        AudioFormat f = getFormat();
        return f.getSampleRate() > 0 ? (long) (frames * 1_000_000L / f.getSampleRate()) : 0;
    }

    @Override
    public final float getLevel() {
        return AudioSystem.NOT_SPECIFIED;
    }

    @Override
    public final Line.Info getLineInfo() {
        return info;
    }

    @Override
    public final Control[] getControls() {
        return new Control[0];
    }

    @Override
    public final boolean isControlSupported(Control.Type control) {
        return false;
    }

    @Override
    public final Control getControl(Control.Type control) {
        throw new IllegalArgumentException("no controls: " + control);
    }

    @Override
    public final void addLineListener(LineListener listener) {
        if (listener != null) listeners.add(listener);
    }

    @Override
    public final void removeLineListener(LineListener listener) {
        listeners.remove(listener);
    }

    private void tell(LineEvent.Type type) {
        if (listeners.isEmpty()) return;
        LineEvent event = new LineEvent(this, type, frames);
        for (LineListener listener : listeners) listener.update(event);
    }

    /** Whole frames of a byte count. */
    final int wholeFrames(int bytes) {
        int frame = getFormat().getFrameSize();
        return bytes / frame * frame;
    }

    static void pause() {
        try {
            Thread.sleep(WAIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
