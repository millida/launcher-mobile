package net.millida.audio;

import javax.sound.sampled.Mixer;
import javax.sound.sampled.spi.MixerProvider;

/**
 * The phone's microphone and speaker for code that asks javax.sound for them.
 *
 * The Android builds of Java carry javax.sound without a single device: there is no ALSA or
 * PulseAudio on a phone. The voice chat of the Millida mod opens its microphone and speaker
 * through javax.sound, so on a phone it said «Mic unavailable» and «Speakers unavailable»
 * (Samsung Galaxy F14, Android 15, 27.11.2026) while the game itself played sound through
 * OpenAL. These two devices route javax.sound into that same OpenAL.
 */
public final class PhoneMixerProvider extends MixerProvider {

    @Override
    public Mixer.Info[] getMixerInfo() {
        return new Mixer.Info[] {PhoneMixer.MICROPHONE.getMixerInfo(), PhoneMixer.SPEAKER.getMixerInfo()};
    }

    @Override
    public Mixer getMixer(Mixer.Info info) {
        // No info asks for the provider's default mixer, the one that plays.
        if (info == null || info == PhoneMixer.SPEAKER.getMixerInfo()) return PhoneMixer.SPEAKER;
        if (info == PhoneMixer.MICROPHONE.getMixerInfo()) return PhoneMixer.MICROPHONE;
        throw new IllegalArgumentException("not a phone audio device: " + info);
    }
}
