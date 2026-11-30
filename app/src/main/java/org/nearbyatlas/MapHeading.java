package org.nearbyatlas;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;
import java.util.function.DoubleConsumer;

final class MapHeading implements SensorEventListener {
    private final Activity activity;
    private final SensorManager sensors;
    private final Sensor rotation;
    private final DoubleConsumer update;
    private final float[] matrix = new float[9];
    private final float[] displayMatrix = new float[9];
    private final float[] orientation = new float[3];
    private double last = Double.NaN;

    MapHeading(Activity activity, DoubleConsumer update) {
        this.activity = activity;
        this.update = update;
        sensors = activity.getSystemService(SensorManager.class);
        rotation = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }

    boolean start() {
        stop();
        return rotation != null && sensors.registerListener(this, rotation, 80_000);
    }

    void stop() {
        sensors.unregisterListener(this);
        last = Double.NaN;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
        int x = SensorManager.AXIS_X, y = SensorManager.AXIS_Y;
        switch (activity.getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90: x = SensorManager.AXIS_Y; y = SensorManager.AXIS_MINUS_X; break;
            case Surface.ROTATION_180: x = SensorManager.AXIS_MINUS_X; y = SensorManager.AXIS_MINUS_Y; break;
            case Surface.ROTATION_270: x = SensorManager.AXIS_MINUS_Y; y = SensorManager.AXIS_X; break;
            default: break;
        }
        if (!SensorManager.remapCoordinateSystem(matrix, x, y, displayMatrix)) return;
        SensorManager.getOrientation(displayMatrix, orientation);
        double heading = (Math.toDegrees(orientation[0]) + 360) % 360;
        if (!Double.isFinite(heading)) return;
        if (Double.isNaN(last) || Math.abs((heading - last + 540) % 360 - 180) >= 2) {
            last = heading;
            update.accept(heading);
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
