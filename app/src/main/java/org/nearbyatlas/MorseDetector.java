package org.nearbyatlas;

import java.util.function.Consumer;

/** Detects keyed tones in audio frames and groups them into Morse characters and words. */
final class MorseDetector {
    // Audio is analyzed in 10 ms chunks; timing thresholds below are expressed in chunks.
    static final int RATE = 16000;
    static final int FRAME = RATE / 100;
    private static final double START_SCORE = 0.28;
    private static final double HOLD_SCORE = 0.15;

    private static final int LOW_HZ = 250, HIGH_HZ = 1800, STEP_HZ = 50;
    private final double[] coefficients = new double[(HIGH_HZ - LOW_HZ) / STEP_HZ + 1];
    private final Consumer<String> output;
    private final StringBuilder symbol = new StringBuilder();
    private final double dotFrames;
    private final boolean acousticNoiseFilter;
    private double noiseRms = 20;
    private double recentToneRms;
    private boolean tone;
    private boolean hasLetter;
    private boolean space;
    private int frames;
    private int transition;
    private int quietSamples;

    MorseDetector(int wordsPerMinute, Consumer<String> output) {
        this(wordsPerMinute, output, false);
    }

    MorseDetector(int wordsPerMinute, Consumer<String> output, boolean acousticNoiseFilter) {
        dotFrames = 120.0 / Math.max(5, Math.min(60, wordsPerMinute));
        this.output = output;
        this.acousticNoiseFilter = acousticNoiseFilter;
        for (int i = 0; i < coefficients.length; i++) {
            coefficients[i] = 2 * Math.cos(2 * Math.PI * (LOW_HZ + STEP_HZ * i) / RATE);
        }
    }

    void accept(short[] samples) {
        boolean detected = detectsTone(samples);
        frames++;
        if (detected != tone) {
            // Require two consistent chunks before accepting a boundary to suppress brief noise.
            if (++transition < 2) return;
            if (tone) {
                int length = frames - transition;
                if (length >= dotFrames * 0.4) {
                    boolean dot = length < dotFrames * 2;
                    if (symbol.length() < 12) symbol.append(dot ? '.' : '-');
                }
            }
            tone = detected;
            frames = transition;
        }
        transition = 0;
        // A two-unit quiet interval ends a character; six units marks a word gap.
        if (!tone && frames >= 2 * dotFrames) finishLetter();
        if (!tone && hasLetter && frames >= 6 * dotFrames) space = true;
    }

    void finishLetter() {
        if (symbol.length() == 0) return;
        output.accept((space ? " " : "") + MorseCode.decode(symbol.toString()));
        symbol.setLength(0);
        hasLetter = true;
        space = false;
    }

    private boolean detectsTone(short[] samples) {
        double energy = 0;
        for (short sample : samples) energy += (double) sample * sample;
        double rms = Math.sqrt(energy / samples.length);
        recentToneRms *= 0.90;
        if (energy < samples.length * 22.0 * 22) return false;

        double peak = 0;
        for (double coefficient : coefficients) {
            double previous = 0;
            double older = 0;
            for (short sample : samples) {
                double next = sample + coefficient * previous - older;
                older = previous;
                previous = next;
            }
            peak = Math.max(peak, previous * previous + older * older - coefficient * previous * older);
        }

        // Normalize Goertzel power so the tone threshold is less sensitive to input volume.
        double score = peak / (energy * samples.length);
        if (!acousticNoiseFilter) return score > 0.19;

        if (score < 0.10) {
            if (quietSamples < 50) {
                noiseRms += (rms - noiseRms) / (quietSamples + 1.0);
                quietSamples++;
            } else {
                noiseRms = noiseRms * 0.995 + rms * 0.005;
            }
        }

        double floor = Math.max(Math.max(28, noiseRms * 1.8), recentToneRms * 0.22);
        if (rms < floor) return false;
        if (score < (tone ? HOLD_SCORE : START_SCORE)) return false;
        recentToneRms = Math.max(recentToneRms, rms);
        return true;
    }
}
