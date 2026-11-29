package net.millida.audio;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Control;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineListener;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * One phone device: the microphone gives capture lines, the speaker gives playback lines.
 * Two devices instead of one let a voice chat that lists devices per direction show each of
 * them only in its own list.
 *
 * Nothing here touches LWJGL: the lines load it only when they open, so a game without it
 * (LWJGL 2 of the old versions) gets an unavailable line, not a missing class.
 */
final class PhoneMixer implements Mixer {

    static final PhoneMixer MICROPHONE = new PhoneMixer(
            "Phone microphone", "The microphone of the phone, through OpenAL", TargetDataLine.class, new int[] {1});
    static final PhoneMixer SPEAKER = new PhoneMixer(
            "Phone speaker", "The speaker or headphones of the phone, through OpenAL", SourceDataLine.class, new int[] {1, 2});

    private final Mixer.Info info;
    private final Class<? extends DataLine> lineClass;
    private final int[] channels;
    private final DataLine.Info lineInfo;

    private PhoneMixer(String name, String description, Class<? extends DataLine> lineClass, int[] channels) {
        this.info = new Mixer.Info(name, "Millida", description, "1") {};
        this.lineClass = lineClass;
        this.channels = channels;
        AudioFormat[] formats = new AudioFormat[channels.length];
        for (int i = 0; i < channels.length; i++) formats[i] = pcm16(AudioSystem.NOT_SPECIFIED, channels[i]);
        this.lineInfo = new DataLine.Info(lineClass, formats, AudioSystem.NOT_SPECIFIED, AudioSystem.NOT_SPECIFIED);
    }

    /** Signed 16-bit little-endian samples: what OpenAL takes as MONO16 and STEREO16 on an arm phone. */
    static AudioFormat pcm16(float rate, int channels) {
        return new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, rate, 16, channels, channels * 2, rate, false);
    }

    /** The format a line can open with: PCM 16-bit little-endian, a channel count this device has, a real rate. */
    boolean takes(AudioFormat format) {
        return fits(format) && format.getSampleRate() > 0;
    }

    /** The same, with an unnamed rate allowed: a question about the device, not yet a line. */
    private boolean fits(AudioFormat format) {
        if (format == null || !AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())) return false;
        if (format.getSampleSizeInBits() != 16 || format.isBigEndian()) return false;
        int n = format.getChannels();
        if (format.getFrameSize() != AudioSystem.NOT_SPECIFIED && format.getFrameSize() != n * 2) return false;
        for (int c : channels) if (c == n) return true;
        return false;
    }

    @Override
    public Mixer.Info getMixerInfo() {
        return info;
    }

    @Override
    public Line.Info[] getSourceLineInfo() {
        return lineClass == SourceDataLine.class ? new Line.Info[] {lineInfo} : new Line.Info[0];
    }

    @Override
    public Line.Info[] getTargetLineInfo() {
        return lineClass == TargetDataLine.class ? new Line.Info[] {lineInfo} : new Line.Info[0];
    }

    @Override
    public Line.Info[] getSourceLineInfo(Line.Info info) {
        return lineClass == SourceDataLine.class && isLineSupported(info) ? new Line.Info[] {lineInfo} : new Line.Info[0];
    }

    @Override
    public Line.Info[] getTargetLineInfo(Line.Info info) {
        return lineClass == TargetDataLine.class && isLineSupported(info) ? new Line.Info[] {lineInfo} : new Line.Info[0];
    }

    @Override
    public boolean isLineSupported(Line.Info info) {
        // The asked kind may be wider than ours (any DataLine), never another one.
        if (info == null || !info.getLineClass().isAssignableFrom(lineClass)) return false;
        if (!(info instanceof DataLine.Info)) return true;
        AudioFormat[] asked = ((DataLine.Info) info).getFormats();
        for (AudioFormat format : asked) if (!fits(format)) return false;
        return true;
    }

    @Override
    public Line getLine(Line.Info info) throws LineUnavailableException {
        if (!isLineSupported(info)) throw new IllegalArgumentException(this.info.getName() + " has no " + info);
        return lineClass == TargetDataLine.class ? new PhoneCaptureLine(this, lineInfo) : new PhonePlaybackLine(this, lineInfo);
    }

    @Override
    public int getMaxLines(Line.Info info) {
        return isLineSupported(info) ? AudioSystem.NOT_SPECIFIED : 0;
    }

    @Override
    public Line[] getSourceLines() {
        return new Line[0];
    }

    @Override
    public Line[] getTargetLines() {
        return new Line[0];
    }

    @Override
    public void synchronize(Line[] lines, boolean maintainSync) {
        throw new IllegalArgumentException("phone lines are not synchronized");
    }

    @Override
    public void unsynchronize(Line[] lines) {
        throw new IllegalArgumentException("phone lines are not synchronized");
    }

    @Override
    public boolean isSynchronizationSupported(Line[] lines, boolean maintainSync) {
        return false;
    }

    // The device itself is always there: each line opens its own OpenAL part.

    @Override
    public Line.Info getLineInfo() {
        return new Line.Info(Mixer.class);
    }

    @Override
    public void open() {
    }

    @Override
    public void close() {
    }

    @Override
    public boolean isOpen() {
        return true;
    }

    @Override
    public Control[] getControls() {
        return new Control[0];
    }

    @Override
    public boolean isControlSupported(Control.Type control) {
        return false;
    }

    @Override
    public Control getControl(Control.Type control) {
        throw new IllegalArgumentException("no controls: " + control);
    }

    @Override
    public void addLineListener(LineListener listener) {
    }

    @Override
    public void removeLineListener(LineListener listener) {
    }
}
