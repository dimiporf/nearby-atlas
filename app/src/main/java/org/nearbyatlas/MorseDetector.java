package org.nearbyatlas;

import java.util.function.Consumer;

final class MorseDetector {
    static final int RATE = 16000;
    static final int FRAME = RATE / 100;
    private final double[] coefficients = new double[17];
    private final double dotFrames;
    private final Consumer<String> output;
    private final StringBuilder symbol = new StringBuilder();
    private boolean tone;
    private boolean hasLetter;
    private boolean space;
    private int frames;
    private int transition;

    MorseDetector(int wordsPerMinute, Consumer<String> output) {
        dotFrames = 120.0 / wordsPerMinute;
        this.output = output;
        for (int i = 0; i < coefficients.length; i++) {
            coefficients[i] = 2 * Math.cos(2 * Math.PI * (400 + 50 * i) / RATE);
        }
    }

    void accept(short[] samples) {
        boolean detected = detectsTone(samples);
        frames++;
        if (detected != tone) {
            if (++transition < 2) return;
            if (tone && frames - transition >= dotFrames * 0.4) {
                if (symbol.length() < 12) symbol.append(frames - transition < 2 * dotFrames ? '.' : '-');
            }
            tone = detected;
            frames = transition;
        }
        transition = 0;
        if (!tone && frames >= 2.5 * dotFrames) finishLetter();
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
        return peak / (energy * samples.length) > 0.19;
    }
}
