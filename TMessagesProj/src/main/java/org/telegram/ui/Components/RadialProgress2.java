/*
 * This is the source code of Telegram for Android v. 2.0.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.Keep;

import org.telegram.easygram.m3e.M3ExpressiveLoader;
import org.telegram.easygram.m3e.M3ExpressiveTrack;
import org.telegram.easygram.m3e.M3PlayPauseIcon;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.Theme;

import java.util.Locale;

public class RadialProgress2 {

    public RectF progressRect = new RectF();
    private View parent;

    // Material 3 Expressive play/pause (morphing icon + shape-morphing container, optional beat bump)
    private boolean expressive;
    private boolean expressiveBeat;
    private boolean m3WasUsed;
    private M3PlayPauseIcon m3Icon;

    private boolean m3ShapeProgress;
    private android.graphics.Path m3ShapePath;

    private static boolean isCancelIcon(int icon) {
        return icon == MediaActionDrawable.ICON_CANCEL || icon == MediaActionDrawable.ICON_CANCEL_FILL;
    }

    /** Download finished: the icon animates from cancel to the file's action (play, open...), not back to download. */
    private static boolean isDownloadSuccess(int previousIcon, int nextIcon) {
        return isCancelIcon(previousIcon) && !isCancelIcon(nextIcon)
                && nextIcon != MediaActionDrawable.ICON_DOWNLOAD && nextIcon != MediaActionDrawable.ICON_NONE;
    }

    // easygram: bounce of the whole button when a download finishes (M3E)
    private static final long M3_BOUNCE_MS = 600;
    private long m3BounceStart = -1;
    private int m3LastNextIcon = -1;

    private void updateM3Bounce() {
        int next = mediaActionDrawable.getCurrentIcon();
        if (next != m3LastNextIcon) {
            if (m3LastNextIcon != -1
                    && mediaActionDrawable.getTransitionProgress() < 1f // animated change, not a recycled cell
                    && isDownloadSuccess(mediaActionDrawable.getPreviousIcon(), next)) {
                notifyM3Success();
            }
            m3LastNextIcon = next;
        }
    }

    /**
     * Success feedback (bounce + optional haptic tap) of the M3E button. Called on its own when a download finishes;
     * the owner calls it for cases the icon change can't tell apart, e.g. a sent photo whose button just hides.
     */
    public void notifyM3Success() {
        if (!M3ExpressiveLoader.enabled() || m3BounceStart >= 0) {
            return; // the bounce of this very success is already running
        }
        m3BounceStart = android.os.SystemClock.uptimeMillis();
        if (parent != null) {
            M3ExpressiveTrack.invalidateNextFrame(parent);
            if (org.telegram.easygram.settings.EasygramPreferences.isDownloadHapticEnabled()) {
                try { // soft "knock" together with the bounce
                    parent.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
                                    ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Scale of the bounce: a quick overshoot that settles back with a small undershoot. */
    private float m3BounceScale() {
        if (m3BounceStart < 0) return 1f;
        float t = (android.os.SystemClock.uptimeMillis() - m3BounceStart) / (float) M3_BOUNCE_MS;
        if (t >= 1f) {
            m3BounceStart = -1;
            return 1f;
        }
        if (parent != null) M3ExpressiveTrack.invalidateNextFrame(parent);
        return 1f + 0.25f * (float) (Math.exp(-4 * t) * Math.sin(2.5 * Math.PI * t));
    }

    // easygram: smooth morph between the plain round button and the progress shape (both directions)
    private static final float M3_SHAPE_MIX_MS = 320f;
    private float m3ShapeMixT; // linear 0..1, eased when drawn
    private long m3ShapeMixLastTime;
    /** Progress the shape had while loading: kept when leaving, as a cancel resets the drawable's progress to 0. */
    private float m3ShapeLastProgress;
    private android.graphics.Path m3TrackPath;
    private Paint m3TrackPaint;
    private int m3CircleBaseAlpha = 255;

    private float updateM3ShapeMix(boolean target) {
        long now = android.os.SystemClock.uptimeMillis();
        long dt = m3ShapeMixLastTime == 0 ? 16 : Math.min(32, now - m3ShapeMixLastTime);
        m3ShapeMixLastTime = now;
        float step = dt / M3_SHAPE_MIX_MS;
        m3ShapeMixT = target ? Math.min(1f, m3ShapeMixT + step) : Math.max(0f, m3ShapeMixT - step);
        if (m3ShapeMixT == (target ? 1f : 0f)) {
            m3ShapeMixLastTime = 0; // settled: the next change starts fresh, not with a stale frame time
        }
        return CubicBezierInterpolator.EASE_BOTH.getInterpolation(m3ShapeMixT);
    }

    /** Non-animated icon change (bind, recycle): no morph, the shape is just there or not. */
    private void snapM3ShapeMix(int icon) {
        m3ShapeMixT = isCancelIcon(icon) ? 1f : 0f;
        m3ShapeMixLastTime = 0;
        if (isCancelIcon(icon)) {
            m3ShapeLastProgress = 0f;
        }
    }

    private void drawM3DownloadShape(Canvas canvas, int centerX, int centerY, float mix, int iconColor, float alphaScale) {
        if (m3ShapePath == null) m3ShapePath = new android.graphics.Path();
        int alpha = circlePaint.getAlpha();
        circlePaint.setAlpha((int) (alpha * 0.22f)); // light disc: the part still to download
        canvas.drawCircle(centerX, centerY, circleRadius, circlePaint);
        circlePaint.setAlpha(alpha);
        float progress;
        if (isCancelIcon(mediaActionDrawable.getCurrentIcon())) {
            progress = m3ShapeLastProgress = mediaActionDrawable.getAnimatedDownloadProgress();
        } else {
            progress = m3ShapeLastProgress; // leaving (cancelled or finished): the mix grows it into the circle
        }
        M3ExpressiveLoader.buildGrowingShape(m3ShapePath, centerX, centerY, circleRadius, progress, mix);
        if (m3CircleBaseAlpha < 250) {
            // translucent button over media: on a dark photo the dark shape is lost on the dark disc, so the part
            // still to load gets a light frosted track (ring between the shape and the button edge)
            if (m3TrackPath == null) {
                m3TrackPath = new android.graphics.Path();
                m3TrackPath.setFillType(android.graphics.Path.FillType.EVEN_ODD);
                m3TrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            }
            m3TrackPath.rewind();
            m3TrackPath.addCircle(centerX, centerY, circleRadius, android.graphics.Path.Direction.CW);
            m3TrackPath.addPath(m3ShapePath);
            m3TrackPaint.setColor(iconColor);
            m3TrackPaint.setAlpha((int) (Color.alpha(iconColor) * 0.3f * alphaScale));
            canvas.drawPath(m3TrackPath, m3TrackPaint);
        }
        canvas.drawPath(m3ShapePath, circlePaint);
        if (parent != null) {
            M3ExpressiveTrack.invalidateNextFrame(parent); // keep it spinning
        }
    }

    public void setExpressive(boolean expressive, boolean reactToBeat) {
        if (this.expressive != expressive || this.expressiveBeat != reactToBeat) {
            this.expressive = expressive;
            this.expressiveBeat = reactToBeat;
            if (parent != null) {
                parent.invalidate();
            }
        }
    }

    private boolean previousCheckDrawable;

    private boolean drawMiniIcon;
    private int progressColor = 0xffffffff;
    private Paint miniProgressBackgroundPaint;

    private Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    public Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint circleMiniPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    public MediaActionDrawable mediaActionDrawable;
    private MediaActionDrawable miniMediaActionDrawable;
    private float miniIconScale = 1.0f;
    private int circleColor;
    private int circlePressedColor;
    public int iconColor;
    private int iconPressedColor;
    private int circleColorKey = -1;
    private int circleCrossfadeColorKey = -1;
    private float circleCrossfadeColorProgress;
    private float circleCheckProgress = 1.0f;
    private int circlePressedColorKey = -1;
    public int iconColorKey = -1;
    private int iconPressedColorKey = -1;
    public ImageReceiver overlayImageView;
    private int circleRadius;
    private boolean isPressed;
    private boolean isPressedMini;
    public float overrideCircleAlpha = 1f;

    private int backgroundStroke;

    private boolean drawBackground = true;

    private Bitmap miniDrawBitmap;
    private Canvas miniDrawCanvas;

    private float overrideAlpha = 1.0f;
    private Theme.ResourcesProvider resourcesProvider;
    private int maxIconSize;
    private float overlayImageAlpha = 1f;

    public float iconScale = 1f;

    public RadialProgress2(View parentView) {
        this(parentView, null);
    }

    public RadialProgress2(View parentView, Theme.ResourcesProvider resourcesProvider) {
        this.resourcesProvider = resourcesProvider;
        miniProgressBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        parent = parentView;

        overlayImageView = new ImageReceiver(parentView);
        overlayImageView.setInvalidateAll(true);

        mediaActionDrawable = new MediaActionDrawable();

        miniMediaActionDrawable = new MediaActionDrawable();
        miniMediaActionDrawable.setMini(true);
        miniMediaActionDrawable.setIcon(MediaActionDrawable.ICON_NONE, false);

        circleRadius = AndroidUtilities.dp(22);
        overlayImageView.setRoundRadius(circleRadius);

        overlayPaint.setColor(0x64000000);

        if (parentView != null) {
            mediaActionDrawable.setDelegate(parentView::invalidate);
            miniMediaActionDrawable.setDelegate(parentView::invalidate);
        }
    }

    public void setParent(View parent) {
        this.parent = parent;
        overlayImageView.setParentView(parent);
        mediaActionDrawable.setDelegate(parent::invalidate);
        miniMediaActionDrawable.setDelegate(parent::invalidate);
    }

    public void setResourcesProvider(Theme.ResourcesProvider resourcesProvider) {
        this.resourcesProvider = resourcesProvider;
    }

    @Keep
    public void setAsMini() {
        mediaActionDrawable.setMini(true);
    }

    @Keep
    public void setCircleRadius(int value) {
        circleRadius = value;
        overlayImageView.setRoundRadius(circleRadius);
    }

    public void setBackgroundStroke(int value) {
        backgroundStroke = value;
        circlePaint.setStrokeWidth(value);
        circlePaint.setStyle(Paint.Style.STROKE);
        invalidateParent();
    }

    public int getRadius() {
        return circleRadius;
    }

    public void setBackgroundDrawable(MessageDrawable drawable) {
        mediaActionDrawable.setBackgroundDrawable(drawable);
        miniMediaActionDrawable.setBackgroundDrawable(drawable);
    }

    @Keep
    public void setBackgroundGradientDrawable(LinearGradient drawable) {
        mediaActionDrawable.setBackgroundGradientDrawable(drawable);
        miniMediaActionDrawable.setBackgroundGradientDrawable(drawable);
    }

    public void setImageOverlay(TLRPC.PhotoSize image, TLRPC.Document document, Object parentObject) {
        final String filter = String.format(Locale.US, "%d_%d", circleRadius * 2, circleRadius * 2);
        overlayImageView.setImage(ImageLocation.getForDocument(image, document), String.format(Locale.US, "%d_%d", circleRadius * 2, circleRadius * 2), null, null, parentObject, 1);
    }

    public void setImageOverlay(TLRPC.PhotoSize image, TLRPC.PhotoSize thumb, TLRPC.Document document, Object parentObject) {
        final String filter = String.format(Locale.US, "%d_%d", circleRadius * 2, circleRadius * 2);
        overlayImageView.setImage(image == null ? null : ImageLocation.getForDocument(image, document), filter, thumb == null ? null : ImageLocation.getForDocument(thumb, document), filter, null, 0, null, parentObject, 1);
    }

    public void setImageOverlay(String url) {
        overlayImageView.setImage(url, url != null ? String.format(Locale.US, "%d_%d", circleRadius * 2, circleRadius * 2) : null, null, null, -1);
    }

    public void setImageOverlay(Bitmap bitmap) {
        overlayImageView.setImageBitmap(bitmap);
    }

    public void onAttachedToWindow() {
        overlayImageView.onAttachedToWindow();
    }

    public void onDetachedFromWindow() {
        overlayImageView.onDetachedFromWindow();
    }

    public void setColorKeys(int circle, int circlePressed, int icon, int iconPressed) {
        circleColorKey = circle;
        circlePressedColorKey = circlePressed;
        iconColorKey = icon;
        iconPressedColorKey = iconPressed;
    }

    @Keep
    public void setColors(int circle, int circlePressed, int icon, int iconPressed) {
        circleColor = circle;
        circlePressedColor = circlePressed;
        iconColor = icon;
        iconPressedColor = iconPressed;
        circleColorKey = -1;
        circlePressedColorKey = -1;
        iconColorKey = -1;
        iconPressedColorKey = -1;
    }

    public void setCircleCrossfadeColor(int color, float progress, float checkProgress) {
        circleCrossfadeColorKey = color;
        circleCrossfadeColorProgress = progress;
        circleCheckProgress = checkProgress;
        miniIconScale = 1.0f;
        if (color >= 0) {
            initMiniIcons();
        }
    }

    public void setDrawBackground(boolean value) {
        drawBackground = value;
    }

    public void setProgressRect(int left, int top, int right, int bottom) {
        progressRect.set(left, top, right, bottom);
    }

    public void setProgressRect(float left, float top, float right, float bottom) {
        progressRect.set(left, top, right, bottom);
    }

    public RectF getProgressRect() {
        return progressRect;
    }

    public void setProgressColor(int color) {
        progressColor = color;
    }

    public void setMiniProgressBackgroundColor(int color) {
        miniProgressBackgroundPaint.setColor(color);
    }

    public void setProgress(float value, boolean animated) {
        if (drawMiniIcon) {
            miniMediaActionDrawable.setProgress(value, animated);
        } else {
            mediaActionDrawable.setProgress(value, animated);
        }
    }

    public float getProgress() {
        return drawMiniIcon ? miniMediaActionDrawable.getProgress() : mediaActionDrawable.getProgress();
    }

    private void invalidateParent() {
        int offset = AndroidUtilities.dp(2);
        parent.invalidate((int) progressRect.left - offset, (int) progressRect.top - offset, (int) progressRect.right + offset * 2, (int) progressRect.bottom + offset * 2);
    }

    public int getIcon() {
        return mediaActionDrawable.getCurrentIcon();
    }

    public int getMiniIcon() {
        return miniMediaActionDrawable.getCurrentIcon();
    }

    @Keep
    public void setIcon(int icon, boolean ifSame, boolean animated) {
        if (ifSame && icon == mediaActionDrawable.getCurrentIcon()) {
            return;
        }
        mediaActionDrawable.setIcon(icon, animated);
        if (!animated) {
            snapM3ShapeMix(icon);
        }
        if (parent != null) {
            if (!animated) {
                parent.invalidate();
            } else {
                invalidateParent();
            }
        }
    }

    public void setMiniIconScale(float scale) {
        miniIconScale = scale;
    }

    public void setMiniIcon(int icon, boolean ifSame, boolean animated) {
        if (icon != MediaActionDrawable.ICON_DOWNLOAD && icon != MediaActionDrawable.ICON_CANCEL && icon != MediaActionDrawable.ICON_NONE) {
            return;
        }
        if (ifSame && icon == miniMediaActionDrawable.getCurrentIcon()) {
            return;
        }
        miniMediaActionDrawable.setIcon(icon, animated);
        drawMiniIcon = icon != MediaActionDrawable.ICON_NONE || miniMediaActionDrawable.getTransitionProgress() < 1.0f;
        if (drawMiniIcon) {
            initMiniIcons();
        }
        if (!animated) {
            parent.invalidate();
        } else {
            invalidateParent();
        }
    }

    public void initMiniIcons() {
        if (miniDrawBitmap == null) {
            try {
                miniDrawBitmap = Bitmap.createBitmap(AndroidUtilities.dp(48), AndroidUtilities.dp(48), Bitmap.Config.ARGB_8888);
                miniDrawCanvas = new Canvas(miniDrawBitmap);
            } catch (Throwable ignore) {

            }
        }
    }

    public boolean swapIcon(int icon) {
        if (mediaActionDrawable.setIcon(icon, false)) {
            snapM3ShapeMix(icon);
            return true;
        }
        return false;
    }

    public void setPressed(boolean value, boolean mini) {
        if (mini) {
            isPressedMini = value;
        } else {
            isPressed = value;
        }
        invalidateParent();
    }

    public void setOverrideAlpha(float alpha) {
        overrideAlpha = alpha;
    }

    public float getOverrideAlpha() {
        return overrideAlpha;
    }

    public float getWholeAlpha() {
        final int currentIcon = mediaActionDrawable.getCurrentIcon();
        final int prevIcon = mediaActionDrawable.getPreviousIcon();

        if (backgroundStroke != 0) {
            if (currentIcon == MediaActionDrawable.ICON_CANCEL) {
                return 1.0f - mediaActionDrawable.getTransitionProgress();
            } else if (prevIcon == MediaActionDrawable.ICON_CANCEL) {
                return mediaActionDrawable.getTransitionProgress();
            } else {
                return 1.0f;
            }
        } else if ((currentIcon == MediaActionDrawable.ICON_CANCEL || currentIcon == MediaActionDrawable.ICON_CHECK || currentIcon == MediaActionDrawable.ICON_EMPTY || currentIcon == MediaActionDrawable.ICON_GIF || currentIcon == MediaActionDrawable.ICON_PLAY) && prevIcon == MediaActionDrawable.ICON_NONE) {
            return mediaActionDrawable.getTransitionProgress();
        } else {
            return currentIcon != MediaActionDrawable.ICON_NONE ? 1.0f : 1.0f - mediaActionDrawable.getTransitionProgress();
        }
    }

    @Keep
    public void draw(Canvas canvas) {
        updateM3Bounce();
        float bounce = m3BounceScale();
        if (bounce != 1f && !progressRect.isEmpty()) {
            canvas.save();
            canvas.scale(bounce, bounce, progressRect.centerX(), progressRect.centerY());
            drawInternal(canvas);
            canvas.restore();
        } else {
            drawInternal(canvas);
        }
    }

    private void drawInternal(Canvas canvas) {
        if (mediaActionDrawable.getCurrentIcon() == MediaActionDrawable.ICON_NONE && mediaActionDrawable.getTransitionProgress() >= 1.0f || progressRect.isEmpty()) {
            m3ShapeMixT = 0f; // hidden: don't resume a half-done morph when it shows up again
            m3ShapeMixLastTime = 0;
            return;
        }

        int currentIcon = mediaActionDrawable.getCurrentIcon();
        final float wholeAlpha = getWholeAlpha();

        if (isPressedMini && circleCrossfadeColorKey < 0) {
            if (iconPressedColorKey >= 0) {
                miniMediaActionDrawable.setColor(getThemedColor(iconPressedColorKey));
            } else {
                miniMediaActionDrawable.setColor(iconPressedColor);
            }
            if (circlePressedColorKey >= 0) {
                circleMiniPaint.setColor(getThemedColor(circlePressedColorKey));
            } else {
                circleMiniPaint.setColor(circlePressedColor);
            }
        } else {
            if (iconColorKey >= 0) {
                miniMediaActionDrawable.setColor(getThemedColor(iconColorKey));
            } else {
                miniMediaActionDrawable.setColor(iconColor);
            }
            if (circleColorKey >= 0) {
                if (circleCrossfadeColorKey >= 0) {
                    circleMiniPaint.setColor(AndroidUtilities.getOffsetColor(getThemedColor(circleColorKey), getThemedColor(circleCrossfadeColorKey), circleCrossfadeColorProgress, circleCheckProgress));
                } else {
                    circleMiniPaint.setColor(getThemedColor(circleColorKey));
                }
            } else {
                circleMiniPaint.setColor(circleColor);
            }
        }

        int color;
        if (isPressed) {
            if (iconPressedColorKey >= 0) {
                mediaActionDrawable.setColor(color = getThemedColor(iconPressedColorKey));
                mediaActionDrawable.setBackColor(getThemedColor(circlePressedColorKey));
            } else {
                mediaActionDrawable.setColor(color = iconPressedColor);
                mediaActionDrawable.setBackColor(circlePressedColor);
            }
            if (circlePressedColorKey >= 0) {
                circlePaint.setColor(getThemedColor(circlePressedColorKey));
            } else {
                circlePaint.setColor(circlePressedColor);
            }
        } else {
            if (iconColorKey >= 0) {
                mediaActionDrawable.setColor(color = getThemedColor(iconColorKey));
                mediaActionDrawable.setBackColor(getThemedColor(circleColorKey));
            } else {
                mediaActionDrawable.setColor(color = iconColor);
                mediaActionDrawable.setBackColor(circleColor);
            }
            if (circleColorKey >= 0) {
                circlePaint.setColor(getThemedColor(circleColorKey));
            } else {
                circlePaint.setColor(circleColor);
            }
        }
        if ((drawMiniIcon || circleCrossfadeColorKey >= 0) && miniDrawCanvas != null) {
            miniDrawBitmap.eraseColor(0);
        }

        int originalAlpha = circlePaint.getAlpha();
        m3CircleBaseAlpha = originalAlpha;
        circlePaint.setAlpha((int) (originalAlpha * wholeAlpha * overrideAlpha * overrideCircleAlpha));
        originalAlpha = circleMiniPaint.getAlpha();
        circleMiniPaint.setAlpha((int) (originalAlpha * wholeAlpha * overrideAlpha));

        boolean drawCircle = true;
        float scale = 1f;
        int centerX;
        int centerY;
        if ((drawMiniIcon || circleCrossfadeColorKey >= 0) && miniDrawCanvas != null) {
            centerX = (int) Math.ceil(progressRect.width() / 2);
            centerY = (int) Math.ceil(progressRect.height() / 2);
        } else {
            centerX = (int) progressRect.centerX();
            centerY = (int) progressRect.centerY();
        }

        if (overlayImageView.hasBitmapImage()) {
            float alpha = overlayImageView.getCurrentAlpha();
            overlayPaint.setAlpha((int) (0x64 * alpha * wholeAlpha * overrideAlpha));
            int c;
            if (alpha >= 1.0f) {
                drawCircle = false;
                c = 0xffffffff;
            } else {
                int r = Color.red(color);
                int g = Color.green(color);
                int b = Color.blue(color);
                int a = Color.alpha(color);

                int rD = (int) ((0xff - r) * alpha);
                int gD = (int) ((0xff - g) * alpha);
                int bD = (int) ((0xff - b) * alpha);
                int aD = (int) ((0xff - a) * alpha);
                c = Color.argb(a + aD, r + rD, g + gD, b + bD);
            }
            mediaActionDrawable.setColor(c);

            overlayImageView.setImageCoords(centerX - circleRadius, centerY - circleRadius, circleRadius * 2, circleRadius * 2);
        }

        int restore = Integer.MIN_VALUE;
        if (miniDrawCanvas != null && circleCrossfadeColorKey >= 0 && circleCheckProgress != 1.0f) {
            restore = miniDrawCanvas.save();
            float scaleMini = 1.0f - 0.1f * (1.0f - circleCheckProgress);
            miniDrawCanvas.scale(scaleMini, scaleMini, centerX, centerY);
        }
        // easygram: M3E download button - the button shape itself shows the progress (growing scalloped shape)
        final int previousIcon = mediaActionDrawable.getPreviousIcon();
        final float iconTransition = mediaActionDrawable.getTransitionProgress();
        // also while the cancel icon is still fading out, otherwise the drawable's own wavy ring shows up for a moment
        final boolean leavingCancel = isCancelIcon(previousIcon) && iconTransition < 1f;
        final boolean m3ShapeAllowed = M3ExpressiveLoader.enabled()
                && drawCircle && drawBackground && backgroundStroke == 0 && !overlayImageView.hasBitmapImage()
                && !((drawMiniIcon || circleCrossfadeColorKey >= 0) && miniDrawCanvas != null);
        final float m3ShapeMix = updateM3ShapeMix(m3ShapeAllowed && isCancelIcon(currentIcon));
        m3ShapeProgress = m3ShapeAllowed && (isCancelIcon(currentIcon) || leavingCancel || m3ShapeMix > 0f);
        mediaActionDrawable.setM3ProgressInContainer(m3ShapeProgress);
        final boolean useM3 = expressive
                && (currentIcon == MediaActionDrawable.ICON_PLAY || currentIcon == MediaActionDrawable.ICON_PAUSE)
                && backgroundStroke == 0;
        if (useM3) {
            if (m3Icon == null) {
                m3Icon = new M3PlayPauseIcon();
            }
            // same target as the stock path: the offscreen canvas when a mini badge / crossfade is drawn on top
            final Canvas target = (drawMiniIcon || circleCrossfadeColorKey >= 0) && miniDrawCanvas != null ? miniDrawCanvas : canvas;
            m3Icon.setPause(currentIcon == MediaActionDrawable.ICON_PAUSE, m3WasUsed);
            boolean animating = m3Icon.update();
            float pulse = 0f;
            if (expressiveBeat && currentIcon == MediaActionDrawable.ICON_PAUSE) {
                org.telegram.easygram.m3e.MusicBeatTracker tracker = org.telegram.easygram.m3e.MusicBeatTracker.getInstance();
                tracker.markInterest();
                pulse = tracker.getPulse();
                animating = true;
            }
            float m3Scale = 1f + 0.08f * pulse;
            if (drawCircle && drawBackground && (currentIcon != MediaActionDrawable.ICON_NONE || wholeAlpha != 0)) {
                m3Icon.drawContainer(target, centerX, centerY, circleRadius, m3Scale, circlePaint);
            }
            int iconColor = color;
            if (overlayImageView.hasBitmapImage()) {
                // album cover clipped to the morphing M3E shape, dimmed, with a light icon on top
                float coverAlpha = overlayImageView.getCurrentAlpha();
                android.graphics.Path shape = m3Icon.buildContainerPath(centerX, centerY, circleRadius, m3Scale);
                target.save();
                target.clipPath(shape);
                float r = circleRadius * m3Scale * 1.06f;
                overlayImageView.setRoundRadius(0);
                overlayImageView.setImageCoords(centerX - r, centerY - r, r * 2, r * 2);
                overlayImageView.setAlpha(wholeAlpha * overrideAlpha * overlayImageAlpha);
                overlayImageView.draw(target);
                overlayImageView.setRoundRadius(circleRadius);
                target.drawPath(shape, overlayPaint);
                target.restore();
                iconColor = androidx.core.graphics.ColorUtils.blendARGB(color, 0xffffffff, coverAlpha);
            }
            if (iconScale != 1f) {
                canvas.save();
                canvas.scale(iconScale, iconScale, centerX, centerY);
            }
            int iconSize = circleRadius;
            if (maxIconSize > 0 && iconSize > maxIconSize) {
                iconSize = maxIconSize;
            }
            m3Icon.drawIcon(target, centerX, centerY, iconSize * 0.46f * m3Scale, iconColor, (int) (255 * wholeAlpha * overrideAlpha));
            if (animating && parent != null) {
                M3ExpressiveTrack.invalidateNextFrame(parent);
            }
        } else {
            if (drawCircle && drawBackground) {
                if ((drawMiniIcon || circleCrossfadeColorKey >= 0) && miniDrawCanvas != null) {
                    miniDrawCanvas.drawCircle(centerX, centerY, circleRadius, circlePaint);
                } else {
                    if (currentIcon != MediaActionDrawable.ICON_NONE || wholeAlpha != 0) {
                        if (backgroundStroke != 0) {
                            canvas.drawCircle(centerX, centerY, (circleRadius - AndroidUtilities.dp(3.5f)), circlePaint);
                        } else if (m3ShapeProgress) {
                            drawM3DownloadShape(canvas, centerX, centerY, m3ShapeMix, color, wholeAlpha * overrideAlpha * overrideCircleAlpha);
                        } else {
                            canvas.drawCircle(centerX, centerY, circleRadius, circlePaint);
                        }
                    }
                }
            }
            if (overlayImageView.hasBitmapImage()) {
                overlayImageView.setAlpha(wholeAlpha * overrideAlpha * overlayImageAlpha);

                if ((drawMiniIcon || circleCrossfadeColorKey >= 0) && miniDrawCanvas != null) {
                    overlayImageView.draw(miniDrawCanvas);
                    miniDrawCanvas.drawCircle(centerX, centerY, circleRadius, overlayPaint);
                } else {
                    overlayImageView.draw(canvas);
                    canvas.drawCircle(centerX, centerY, circleRadius, overlayPaint);
                }
            }
            int iconSize = circleRadius;
            if (maxIconSize > 0 && iconSize > maxIconSize) {
                iconSize = maxIconSize;
            }
            if (iconScale != 1f) {
                canvas.save();
                canvas.scale(iconScale, iconScale, centerX, centerY);
            }
            mediaActionDrawable.setBounds(centerX - iconSize, centerY - iconSize, centerX + iconSize, centerY + iconSize);
            mediaActionDrawable.setHasOverlayImage(overlayImageView.hasBitmapImage());
            if ((drawMiniIcon || circleCrossfadeColorKey >= 0)) {
                if (miniDrawCanvas != null) {
                    mediaActionDrawable.draw(miniDrawCanvas);
                } else {
                    mediaActionDrawable.draw(canvas);
                }
            } else {
                mediaActionDrawable.setOverrideAlpha(overrideAlpha);
                mediaActionDrawable.draw(canvas);
            }
        }
        m3WasUsed = useM3;
        if (restore != Integer.MIN_VALUE && miniDrawCanvas != null) {
            miniDrawCanvas.restoreToCount(restore);
        }

        if ((drawMiniIcon || circleCrossfadeColorKey >= 0)) {
            int offset;
            int size;
            float cx;
            float cy;
            if (Math.abs(progressRect.width() - AndroidUtilities.dp(44)) < AndroidUtilities.density) {
                offset = 0;
                size = 20;
                cx = progressRect.centerX() + AndroidUtilities.dp(16 + offset);
                cy = progressRect.centerY() + AndroidUtilities.dp(16 + offset);
            } else {
                offset = 2;
                size = 22;
                cx = progressRect.centerX() + AndroidUtilities.dp(18);
                cy = progressRect.centerY() + AndroidUtilities.dp(18);
            }
            int halfSize = size / 2;

            float alpha;
            if (drawMiniIcon) {
                alpha = miniMediaActionDrawable.getCurrentIcon() != MediaActionDrawable.ICON_NONE ? 1.0f : 1.0f - miniMediaActionDrawable.getTransitionProgress();
                if (alpha == 0.0f) {
                    drawMiniIcon = false;
                }
            } else {
                alpha = 1.0f;
            }

            if (miniDrawCanvas != null) {
                miniDrawCanvas.drawCircle(AndroidUtilities.dp(18 + size + offset), AndroidUtilities.dp(18 + size + offset), AndroidUtilities.dp(halfSize + 1) * alpha * miniIconScale, Theme.checkboxSquare_eraserPaint);
            } else {
                miniProgressBackgroundPaint.setColor(progressColor);
                canvas.drawCircle(cx, cy, AndroidUtilities.dp(12), miniProgressBackgroundPaint);
            }

            if (miniDrawCanvas != null) {
                canvas.drawBitmap(miniDrawBitmap, (int) progressRect.left, (int) progressRect.top, null);
            }

            restore = Integer.MIN_VALUE;
            if (miniIconScale < 1.0f) {
                restore = canvas.save();
                canvas.scale(miniIconScale, miniIconScale, cx, cy);
            }

            canvas.drawCircle(cx, cy, AndroidUtilities.dp(halfSize) * alpha + AndroidUtilities.dp(1) * (1.0f - circleCheckProgress), circleMiniPaint);
            if (drawMiniIcon) {
                miniMediaActionDrawable.setBounds((int) (cx - AndroidUtilities.dp(halfSize) * alpha), (int) (cy - AndroidUtilities.dp(halfSize) * alpha), (int) (cx + AndroidUtilities.dp(halfSize) * alpha), (int) (cy + AndroidUtilities.dp(halfSize) * alpha));
                miniMediaActionDrawable.draw(canvas);
            }
            if (restore != Integer.MIN_VALUE) {
                canvas.restoreToCount(restore);
            }
        }
        if (iconScale != 1f) {
            canvas.restore();
        }
    }

    public int getCircleColorKey() {
        return circleColorKey;
    }

    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    public void setMaxIconSize(int maxSize) {
        this.maxIconSize = maxSize;
    }

    public void setOverlayImageAlpha(float overlayImageAlpha) {
        this.overlayImageAlpha = overlayImageAlpha;
    }

    public float getTransitionProgress() {
        return drawMiniIcon ? miniMediaActionDrawable.getTransitionProgress() : mediaActionDrawable.getTransitionProgress();
    }
}
