package com.paras.zex.admin;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.Size;
import java.nio.ByteBuffer;
import java.util.Collections;

/** Front-camera still capture for wrong-PIN alerts (owner-visible feature, toggle in Setup). */
public class PhotoCapture {
    public interface Callback { void done(String base64JpegOrNull); }

    public static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    public static void captureFront(Context ctx, Callback cb) {
        final Context app = ctx.getApplicationContext();
        if (!hasPermission(app)) { cb.done(null); return; }
        HandlerThread thread = new HandlerThread("zex-photo");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        final boolean[] finished = {false};
        Runnable fail = () -> {
            if (!finished[0]) { finished[0] = true; cb.done(null); thread.quitSafely(); }
        };
        handler.postDelayed(fail, 9000);
        try {
            CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
            String frontId = null; Size size = new Size(640, 480);
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontId = id;
                    Size[] sizes = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                            .getOutputSizes(ImageFormat.JPEG);
                    if (sizes != null) {
                        Size best = null;
                        for (Size s : sizes) {
                            if (s.getWidth() >= 480 && s.getWidth() <= 1280
                                    && (best == null || s.getWidth() < best.getWidth())) best = s;
                        }
                        if (best != null) size = best;
                    }
                    break;
                }
            }
            if (frontId == null) { fail.run(); return; }
            ImageReader reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 1);
            reader.setOnImageAvailableListener(r -> {
                try (Image img = r.acquireLatestImage()) {
                    if (img == null) { fail.run(); return; }
                    ByteBuffer buf = img.getPlanes()[0].getBuffer();
                    byte[] bytes = new byte[buf.remaining()];
                    buf.get(bytes);
                    if (!finished[0]) {
                        finished[0] = true;
                        cb.done(Base64.encodeToString(bytes, Base64.NO_WRAP));
                    }
                } catch (Exception e) { fail.run(); }
                thread.quitSafely();
            }, handler);
            cm.openCamera(frontId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    try {
                        camera.createCaptureSession(Collections.singletonList(reader.getSurface()),
                            new CameraCaptureSession.StateCallback() {
                                @Override public void onConfigured(CameraCaptureSession session) {
                                    try {
                                        CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                        b.addTarget(reader.getSurface());
                                        b.set(CaptureRequest.JPEG_QUALITY, (byte) 70);
                                        session.capture(b.build(), null, handler);
                                    } catch (Exception e) { fail.run(); }
                                }
                                @Override public void onConfigureFailed(CameraCaptureSession s) { fail.run(); }
                            }, handler);
                    } catch (Exception e) { fail.run(); }
                }
                @Override public void onDisconnected(CameraDevice camera) { camera.close(); fail.run(); }
                @Override public void onError(CameraDevice camera, int error) { camera.close(); fail.run(); }
            }, handler);
        } catch (Exception e) { fail.run(); }
    }
}
