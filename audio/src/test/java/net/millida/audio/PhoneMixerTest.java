package net.millida.audio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import org.junit.Test;

/**
 * The questions the voice chat of the Millida mod asks javax.sound, with its own formats:
 * capture 48 kHz 16-bit mono, playback 48 kHz 16-bit stereo, both signed little-endian.
 * No OpenAL here: only which device answers which question.
 */
public class PhoneMixerTest {

    private static final AudioFormat CAPTURE = new AudioFormat(48000f, 16, 1, true, false);
    private static final AudioFormat PLAYBACK = new AudioFormat(48000f, 16, 2, true, false);

    private static List<String> names(DataLine.Info wanted) {
        List<String> out = new ArrayList<>();
        PhoneMixerProvider provider = new PhoneMixerProvider();
        for (Mixer.Info info : provider.getMixerInfo()) {
            if (provider.getMixer(info).isLineSupported(wanted)) out.add(info.getName());
        }
        return out;
    }

    @Test
    public void the_microphone_list_holds_only_the_microphone() {
        assertEquals(List.of("Phone microphone"), names(new DataLine.Info(TargetDataLine.class, CAPTURE)));
    }

    @Test
    public void the_speaker_list_holds_only_the_speaker() {
        assertEquals(List.of("Phone speaker"), names(new DataLine.Info(SourceDataLine.class, PLAYBACK)));
    }

    @Test
    public void formats_openal_cannot_take_are_refused() {
        assertEquals("big-endian samples", List.of(), names(new DataLine.Info(TargetDataLine.class, new AudioFormat(48000f, 16, 1, true, true))));
        assertEquals("8-bit samples", List.of(), names(new DataLine.Info(SourceDataLine.class, new AudioFormat(48000f, 8, 2, true, false))));
        assertEquals("a stereo microphone", List.of(), names(new DataLine.Info(TargetDataLine.class, PLAYBACK)));
    }

    @Test
    public void any_sample_rate_is_taken() {
        assertEquals(List.of("Phone speaker"), names(new DataLine.Info(SourceDataLine.class, new AudioFormat(44100f, 16, 1, true, false))));
    }

    @Test
    public void a_line_comes_of_the_right_kind_without_touching_openal() throws Exception {
        Line mic = PhoneMixer.MICROPHONE.getLine(new DataLine.Info(TargetDataLine.class, CAPTURE));
        Line speaker = PhoneMixer.SPEAKER.getLine(new DataLine.Info(SourceDataLine.class, PLAYBACK));
        assertTrue(mic instanceof TargetDataLine);
        assertTrue(speaker instanceof SourceDataLine);
        assertFalse("a line is closed until opened", mic.isOpen());
    }

    @Test
    public void the_default_mixer_of_the_provider_plays() {
        assertSame(PhoneMixer.SPEAKER, new PhoneMixerProvider().getMixer(null));
        assertArrayEquals(new Line.Info[0], PhoneMixer.SPEAKER.getTargetLineInfo());
        assertEquals(1, PhoneMixer.MICROPHONE.getTargetLineInfo().length);
    }

    @Test
    public void the_jar_announces_the_provider_to_java() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/META-INF/services/javax.sound.sampled.spi.MixerProvider")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            assertEquals(PhoneMixerProvider.class.getName(), text);
        }
    }
}
