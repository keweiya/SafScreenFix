package com.keweiya.safscreenfix;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Checkable;

/** Custom HyperOS-styled widgets and vector glyphs drawn with Canvas — zero external deps. */
final class UiKit {

    static final class Palette {
        final boolean dark;
        final int bg;
        final int card;
        final int cardElevated;
        final int stroke;
        final int divider;
        final int textPrimary;
        final int textSecondary;
        final int textMuted;
        final int accent;
        final int accentSoft;
        final int accentRipple;
        final int green;
        final int greenSoft;
        final int amber;
        final int amberSoft;
        final int switchOffTrack;
        final int chipBg;
        final int inputBg;
        final int ripple;

        Palette(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = Color.rgb(15, 17, 21);
                card = Color.rgb(25, 28, 34);
                cardElevated = Color.rgb(32, 36, 44);
                stroke = Color.argb(26, 255, 255, 255);
                divider = Color.argb(20, 255, 255, 255);
                textPrimary = Color.rgb(241, 244, 249);
                textSecondary = Color.rgb(154, 163, 178);
                textMuted = Color.rgb(108, 117, 132);
                accent = Color.rgb(88, 145, 255);
                accentSoft = Color.argb(38, 88, 145, 255);
                accentRipple = Color.argb(56, 88, 145, 255);
                green = Color.rgb(66, 206, 136);
                greenSoft = Color.argb(36, 66, 206, 136);
                amber = Color.rgb(247, 181, 69);
                amberSoft = Color.argb(38, 247, 181, 69);
                switchOffTrack = Color.rgb(60, 66, 78);
                chipBg = Color.rgb(36, 40, 49);
                inputBg = Color.rgb(33, 37, 45);
                ripple = Color.argb(28, 255, 255, 255);
            } else {
                bg = Color.rgb(245, 246, 248);
                card = Color.WHITE;
                cardElevated = Color.rgb(248, 249, 252);
                stroke = Color.argb(14, 15, 23, 42);
                divider = Color.argb(16, 15, 23, 42);
                textPrimary = Color.rgb(21, 24, 30);
                textSecondary = Color.rgb(107, 114, 128);
                textMuted = Color.rgb(148, 156, 169);
                accent = Color.rgb(47, 107, 255);
                accentSoft = Color.argb(24, 47, 107, 255);
                accentRipple = Color.argb(40, 47, 107, 255);
                green = Color.rgb(22, 163, 74);
                greenSoft = Color.argb(24, 22, 163, 74);
                amber = Color.rgb(217, 119, 6);
                amberSoft = Color.argb(26, 217, 119, 6);
                switchOffTrack = Color.rgb(215, 219, 226);
                chipBg = Color.rgb(239, 241, 245);
                inputBg = Color.rgb(238, 240, 244);
                ripple = Color.argb(20, 15, 23, 42);
            }
        }
    }

    static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    static float dpf(Context ctx, float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics());
    }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    static GradientDrawable roundedStroke(int color, float radiusPx, int strokeWidthPx, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        d.setStroke(strokeWidthPx, strokeColor);
        return d;
    }

    static Drawable rippleRounded(int fillColor, int rippleColor, float radiusPx) {
        GradientDrawable content = rounded(fillColor, radiusPx);
        GradientDrawable mask = rounded(Color.WHITE, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    static Drawable rippleTransparent(int rippleColor, float radiusPx) {
        GradientDrawable mask = rounded(Color.WHITE, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask);
    }

    static int blendColor(int from, int to, float ratio) {
        float inv = 1f - ratio;
        int a = Math.round(Color.alpha(from) * inv + Color.alpha(to) * ratio);
        int r = Math.round(Color.red(from) * inv + Color.red(to) * ratio);
        int g = Math.round(Color.green(from) * inv + Color.green(to) * ratio);
        int b = Math.round(Color.blue(from) * inv + Color.blue(to) * ratio);
        return Color.argb(a, r, g, b);
    }

    /** Crisp HyperOS / iOS-inspired pill switch with smooth animated thumb and color transition. */
    static final class PillSwitch extends View implements Checkable {
        public interface OnCheckedChangeListener {
            void onCheckedChanged(PillSwitch view, boolean isChecked);
        }

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final int onColor;
        private final int offColor;
        private final int widthPx;
        private final int heightPx;
        private final float thumbInset;
        private boolean checked;
        private float progress;
        private ValueAnimator animator;
        private OnCheckedChangeListener listener;

        PillSwitch(Context ctx, int onColor, int offColor) {
            super(ctx);
            this.onColor = onColor;
            this.offColor = offColor;
            this.widthPx = dp(ctx, 48);
            this.heightPx = dp(ctx, 28);
            this.thumbInset = dpf(ctx, 3f);
            setClickable(true);
            setFocusable(true);
        }

        void setOnCheckedChangeListener(OnCheckedChangeListener l) {
            this.listener = l;
        }

        void setCheckedSilent(boolean value, boolean animate) {
            if (this.checked == value && !animate) {
                progress = value ? 1f : 0f;
                invalidate();
                return;
            }
            this.checked = value;
            animateTo(value ? 1f : 0f, animate);
        }

        @Override public void setChecked(boolean value) {
            if (this.checked == value) return;
            this.checked = value;
            animateTo(value ? 1f : 0f, true);
            if (listener != null) listener.onCheckedChanged(this, value);
        }

        @Override public boolean isChecked() {
            return checked;
        }

        @Override public void toggle() {
            if (!isEnabled()) return;
            setChecked(!checked);
        }

        @Override public boolean performClick() {
            toggle();
            return super.performClick();
        }

        private void animateTo(float target, boolean animate) {
            if (animator != null) animator.cancel();
            if (!animate || !isAttachedToWindow()) {
                progress = target;
                invalidate();
                return;
            }
            animator = ValueAnimator.ofFloat(progress, target);
            animator.setDuration(190);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(widthPx, heightPx);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            float alphaScale = isEnabled() ? 1f : 0.45f;

            trackRect.set(0, 0, w, h);
            int trackColor = blendColor(offColor, onColor, progress);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(trackColor);
            paint.setAlpha(Math.round(Color.alpha(trackColor) * alphaScale));
            canvas.drawRoundRect(trackRect, r, r, paint);

            float thumbRadius = (h - thumbInset * 2f) * 0.5f;
            float startX = thumbInset + thumbRadius;
            float endX = w - thumbInset - thumbRadius;
            float cx = startX + (endX - startX) * progress;
            float cy = h * 0.5f;

            // Subtle thumb drop shadow
            paint.setColor(Color.argb(Math.round(32 * alphaScale), 0, 0, 0));
            canvas.drawCircle(cx, cy + dpf(getContext(), 0.8f), thumbRadius, paint);

            paint.setColor(Color.WHITE);
            paint.setAlpha(Math.round(255 * alphaScale));
            canvas.drawCircle(cx, cy, thumbRadius, paint);
        }
    }

    /** Crisp custom vector icons rendered via Canvas so there are zero blurry bitmaps. */
    enum Glyph {
        FOLDER, SCREEN, SHIELD_CHECK, CHEVRON, SEARCH, CLOSE, SYNC, INFO, CHECK, CLEAR_CIRCLE
    }

    static final class GlyphView extends View {
        private final Glyph glyph;
        private int color;
        private final int sizePx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        GlyphView(Context ctx, Glyph glyph, int color, int sizeDp) {
            super(ctx);
            this.glyph = glyph;
            this.color = color;
            this.sizePx = dp(ctx, sizeDp);
        }

        void setColor(int color) {
            if (this.color != color) {
                this.color = color;
                invalidate();
            }
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(sizePx, sizePx);
        }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            float u = s / 24f;
            paint.reset();
            paint.setAntiAlias(true);
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            switch (glyph) {
                case FOLDER: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.9f * u);
                    path.reset();
                    path.moveTo(3f * u, 7f * u);
                    path.quadTo(3f * u, 5f * u, 5f * u, 5f * u);
                    path.lineTo(9.2f * u, 5f * u);
                    path.lineTo(11.2f * u, 7.5f * u);
                    path.lineTo(19f * u, 7.5f * u);
                    path.quadTo(21f * u, 7.5f * u, 21f * u, 9.5f * u);
                    path.lineTo(21f * u, 17.5f * u);
                    path.quadTo(21f * u, 19.5f * u, 19f * u, 19.5f * u);
                    path.lineTo(5f * u, 19.5f * u);
                    path.quadTo(3f * u, 19.5f * u, 3f * u, 17.5f * u);
                    path.close();
                    c.drawPath(path, paint);
                    // Small unlock checkmark inside
                    path.reset();
                    path.moveTo(9f * u, 13.8f * u);
                    path.lineTo(11.2f * u, 16f * u);
                    path.lineTo(15.5f * u, 11.4f * u);
                    c.drawPath(path, paint);
                    break;
                }
                case SCREEN: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.9f * u);
                    rect.set(2.8f * u, 4.5f * u, 21.2f * u, 16.5f * u);
                    c.drawRoundRect(rect, 2.5f * u, 2.5f * u, paint);
                    c.drawLine(8.5f * u, 19.8f * u, 15.5f * u, 19.8f * u, paint);
                    c.drawLine(12f * u, 16.5f * u, 12f * u, 19.8f * u, paint);
                    // Center record dot
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(12f * u, 10.5f * u, 2.4f * u, paint);
                    break;
                }
                case SHIELD_CHECK: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.9f * u);
                    path.reset();
                    path.moveTo(12f * u, 3f * u);
                    path.lineTo(19.5f * u, 6.2f * u);
                    path.lineTo(19.5f * u, 11.8f * u);
                    path.cubicTo(19.5f * u, 16.4f * u, 16.2f * u, 19.6f * u, 12f * u, 21f * u);
                    path.cubicTo(7.8f * u, 19.6f * u, 4.5f * u, 16.4f * u, 4.5f * u, 11.8f * u);
                    path.lineTo(4.5f * u, 6.2f * u);
                    path.close();
                    c.drawPath(path, paint);
                    path.reset();
                    path.moveTo(8.8f * u, 12.2f * u);
                    path.lineTo(11f * u, 14.4f * u);
                    path.lineTo(15.5f * u, 9.8f * u);
                    c.drawPath(path, paint);
                    break;
                }
                case CHEVRON: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.0f * u);
                    path.reset();
                    path.moveTo(9.2f * u, 6.2f * u);
                    path.lineTo(15f * u, 12f * u);
                    path.lineTo(9.2f * u, 17.8f * u);
                    c.drawPath(path, paint);
                    break;
                }
                case SEARCH: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.0f * u);
                    c.drawCircle(10.8f * u, 10.8f * u, 6.2f * u, paint);
                    c.drawLine(15.4f * u, 15.4f * u, 20f * u, 20f * u, paint);
                    break;
                }
                case CLOSE: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.1f * u);
                    c.drawLine(6.5f * u, 6.5f * u, 17.5f * u, 17.5f * u, paint);
                    c.drawLine(17.5f * u, 6.5f * u, 6.5f * u, 17.5f * u, paint);
                    break;
                }
                case SYNC: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.0f * u);
                    rect.set(4.5f * u, 4.5f * u, 19.5f * u, 19.5f * u);
                    c.drawArc(rect, -60, 260, false, paint);
                    path.reset();
                    path.moveTo(15.8f * u, 4.4f * u);
                    path.lineTo(19.2f * u, 5.2f * u);
                    path.lineTo(17.8f * u, 8.6f * u);
                    c.drawPath(path, paint);
                    break;
                }
                case INFO: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.9f * u);
                    c.drawCircle(12f * u, 12f * u, 8.5f * u, paint);
                    c.drawLine(12f * u, 11.2f * u, 12f * u, 16.4f * u, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(12f * u, 8.1f * u, 1.15f * u, paint);
                    break;
                }
                case CHECK: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.3f * u);
                    path.reset();
                    path.moveTo(5.5f * u, 12.4f * u);
                    path.lineTo(10f * u, 16.8f * u);
                    path.lineTo(18.8f * u, 7.6f * u);
                    c.drawPath(path, paint);
                    break;
                }
                case CLEAR_CIRCLE: {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setAlpha(90);
                    c.drawCircle(12f * u, 12f * u, 8.8f * u, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setColor(Color.WHITE);
                    paint.setAlpha(240);
                    paint.setStrokeWidth(1.9f * u);
                    c.drawLine(8.8f * u, 8.8f * u, 15.2f * u, 15.2f * u, paint);
                    c.drawLine(15.2f * u, 8.8f * u, 8.8f * u, 15.2f * u, paint);
                    break;
                }
            }
        }
    }

    /** Small circular status dot. */
    static final class StatusDot extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color;
        private final int sizePx;

        StatusDot(Context ctx, int color, int sizeDp) {
            super(ctx);
            this.color = color;
            this.sizePx = dp(ctx, sizeDp);
        }

        void setColor(int color) {
            if (this.color != color) {
                this.color = color;
                invalidate();
            }
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(sizePx, sizePx);
        }

        @Override protected void onDraw(Canvas canvas) {
            float r = Math.min(getWidth(), getHeight()) * 0.5f;
            paint.setColor(color);
            canvas.drawCircle(getWidth() * 0.5f, getHeight() * 0.5f, r, paint);
        }
    }

    private UiKit() {}
}
