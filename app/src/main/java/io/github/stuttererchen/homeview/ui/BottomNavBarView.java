package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * High-performance iOS Liquid Glass always-open bottom-center compact capsule navigation bar (v5.54):
 * - Ultra-compact 40dp height with dynamic active-tab label expansion & constant ~266dp width
 * - Scroll-aware translucency fade (62% while scrolling, auto-restores after 450ms) with zero FBO layers
 * - Re-tapping the active tab triggers smooth scroll-to-top via onTabReselected
 */
public final class BottomNavBarView extends View implements StateStore.EntityListener {
    public interface OnTabSelectedListener {
        void onTabSelected(int index);
        void onTabReselected(int index);
    }

    public static final class TabSpec {
        public final String title;
        public final String icon;
        public final List<String> activeEntityIds;

        public TabSpec(String title, String icon, String entityId) {
            this.title = title;
            this.icon = icon;
            if (entityId != null && !entityId.isEmpty()) {
                this.activeEntityIds = Collections.singletonList(entityId);
            } else {
                this.activeEntityIds = Collections.emptyList();
            }
        }

        public TabSpec(String title, String icon, List<String> activeEntityIds) {
            this.title = title;
            this.icon = icon;
            this.activeEntityIds = activeEntityIds != null
                    ? new ArrayList<>(activeEntityIds)
                    : Collections.<String>emptyList();
        }
    }

    private static final float SLOT_STIFFNESS = 340f;
    private static final float SLOT_DAMPING = 28.0f;
    private static final float IND_STIFFNESS = 340f;
    private static final float IND_DAMPING = 27.5f;
    private static final float SCROLL_DIM_ALPHA = 0.62f;
    private static final long SCROLL_RESTORE_DELAY_MS = 450L;

    private final List<TabSpec> specs;
    private final Bitmap[] tabIcons;
    private final boolean[] tabIsColor;
    private final boolean[] tabActive;
    private final float[] slotExpPos;
    private final float[] slotExpVel;
    private final float[] slotWidths;
    private final float[] slotLefts;
    private final StateStore store;
    private final OnTabSelectedListener listener;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;

    private final float pillH;
    private final float innerPadH;
    private final float innerPadV;
    private final float iconSlotW;
    private final float selectedSlotW;
    private final float totalSlotsW;
    private final float pillW;
    private final float padL;
    private final float padT;
    private final float padR;
    private final float padB;

    private int activeIndex = 0;
    private float indicatorTarget = 0f;
    private float indicatorPos = 0f;
    private float indicatorVel = 0f;
    private float scrollDimPos = 1f;
    private float scrollDimTarget = 1f;
    private long lastFrameMs = 0L;
    private boolean animating = false;
    private boolean refreshPending = false;

    private boolean downInside = false;
    private final int[] screenLoc = new int[2];

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF shadowRect = new RectF();
    private final RectF pillRect = new RectF();
    private final RectF rimRect = new RectF();
    private final RectF indRect = new RectF();
    private final RectF indRimRect = new RectF();

    private final float rimStrokeW;
    private final float iconSz;
    private final Typeface tabSelectedTf;
    private final GlassTouchEffect glassTouch;
    private Shader cachedBaseShader;
    private Shader cachedRimShader;
    private float lastIndTop = -1f;
    private Shader cachedIndShader;
    private Shader cachedIndRimShader;

    private final Runnable animRunnable = new Runnable() {
        @Override
        public void run() {
            stepPhysics();
        }
    };

    private final Runnable restoreOpacityRunnable = new Runnable() {
        @Override
        public void run() {
            scrollDimTarget = 1f;
            ensureAnimating();
        }
    };

    private final Runnable refreshDotsRunnable = new Runnable() {
        @Override
        public void run() {
            refreshPending = false;
            if (refreshActiveDots()) {
                invalidate();
            }
        }
    };

    public BottomNavBarView(Context ctx, List<TabSpec> specs, StateStore store, OnTabSelectedListener listener) {
        super(ctx);
        this.specs = new ArrayList<>(specs);
        this.store = store;
        this.listener = listener;
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.tabSelectedTf = Fonts.bold(ctx);

        textPaint.setTextSize(12.5f * density);
        textPaint.setTypeface(tabSelectedTf);

        int n = Math.max(1, this.specs.size());
        this.pillH = 40f * density;
        this.innerPadH = 5f * density;
        this.innerPadV = 4f * density;
        this.iconSz = 20f * density;
        this.iconSlotW = 42f * density;

        float maxLabelW = 0f;
        for (int i = 0; i < this.specs.size(); i++) {
            String t = this.specs.get(i).title;
            if (t != null) {
                float w = textPaint.measureText(t);
                if (w > maxLabelW) maxLabelW = w;
            }
        }
        float idealSelectedW = maxLabelW + (20f + 5f + 4.5f + 4.5f + 22f) * density;
        this.selectedSlotW = clamp(idealSelectedW, 86f * density, 105f * density);
        this.totalSlotsW = (n > 1)
                ? ((n - 1) * this.iconSlotW + this.selectedSlotW)
                : this.selectedSlotW;
        this.pillW = this.totalSlotsW + this.innerPadH * 2f;

        this.padL = 8f * density;
        this.padT = 6f * density;
        this.padR = 8f * density;
        this.padB = 8f * density;
        this.rimStrokeW = Math.max(1f, 1.0f * density);

        this.tabIcons = new Bitmap[n];
        this.tabIsColor = new boolean[n];
        this.tabActive = new boolean[n];
        this.slotExpPos = new float[n];
        this.slotExpVel = new float[n];
        this.slotWidths = new float[n];
        this.slotLefts = new float[n];
        this.slotExpPos[0] = 1f;

        Set<String> subscribed = new HashSet<>();
        for (int i = 0; i < this.specs.size(); i++) {
            TabSpec sp = this.specs.get(i);
            if (MdiIcons.hasColorIcon(ctx, sp.icon)) {
                tabIsColor[i] = true;
                tabIcons[i] = MdiIcons.getColorBitmap(ctx, sp.icon, iconSz);
            } else {
                tabIcons[i] = MdiIcons.getAlphaBitmap(ctx, sp.icon, iconSz);
            }
            for (String eid : sp.activeEntityIds) {
                if (eid != null && !eid.isEmpty() && subscribed.add(eid)) {
                    store.subscribe(eid, this);
                }
            }
        }

        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(Theme.NAV_SHADOW);
        glassBgPaint.setStyle(Paint.Style.FILL);

        rimStrokePaint.setStyle(Paint.Style.STROKE);
        rimStrokePaint.setStrokeWidth(rimStrokeW);

        indicatorPaint.setStyle(Paint.Style.FILL);
        indicatorRimPaint.setStyle(Paint.Style.STROKE);
        indicatorRimPaint.setStrokeWidth(rimStrokeW);

        dotPaint.setStyle(Paint.Style.FILL);

        setHapticFeedbackEnabled(true);
        forceHasOverlappingRendering(false);
        this.glassTouch = new GlassTouchEffect(this);
        this.glassTouch.setLightSurface(!Theme.isNight());
        computeSlotLayout();
        refreshActiveDots();
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Math.round(padL + pillW + padR);
        int h = Math.round(padT + pillH + padB);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(animRunnable);
        handler.removeCallbacks(restoreOpacityRunnable);
        removeCallbacks(refreshDotsRunnable);
        animating = false;
        refreshPending = false;
        glassTouch.cancelImmediate();
        super.onDetachedFromWindow();
    }

    public boolean isPointInsideBar(float rawX, float rawY) {
        getLocationOnScreen(screenLoc);
        float margin = 4f * density;
        float left = screenLoc[0] + padL - margin;
        float top = screenLoc[1] + padT - margin;
        float right = screenLoc[0] + padL + pillW + margin;
        float bottom = screenLoc[1] + padT + pillH + margin;
        return rawX >= left && rawX <= right && rawY >= top && rawY <= bottom;
    }

    public void onHostPageScrolled() {
        if (!downInside) {
            scrollDimTarget = SCROLL_DIM_ALPHA;
        }
        handler.removeCallbacks(restoreOpacityRunnable);
        handler.postDelayed(restoreOpacityRunnable, SCROLL_RESTORE_DELAY_MS);
        ensureAnimating();
    }

    public void setActiveIndex(int index) {
        if (index < 0 || index >= specs.size()) return;
        this.activeIndex = index;
        this.indicatorTarget = index;
        if (getWidth() == 0) {
            this.indicatorPos = index;
            this.indicatorVel = 0f;
            for (int i = 0; i < specs.size(); i++) {
                slotExpPos[i] = (i == index) ? 1f : 0f;
                slotExpVel[i] = 0f;
            }
            computeSlotLayout();
            invalidate();
        } else {
            ensureAnimating();
        }
    }

    public int getActiveIndex() {
        return activeIndex;
    }

    private void computeSlotLayout() {
        int n = specs.size();
        if (n <= 0) return;
        float sumRaw = 0f;
        float span = selectedSlotW - iconSlotW;
        for (int i = 0; i < n; i++) {
            float raw = iconSlotW + span * clamp(slotExpPos[i], 0f, 1.06f);
            slotWidths[i] = raw;
            sumRaw += raw;
        }
        float scale = totalSlotsW / Math.max(1f, sumRaw);
        float curL = padL + innerPadH;
        for (int i = 0; i < n; i++) {
            slotWidths[i] *= scale;
            slotLefts[i] = curL;
            curL += slotWidths[i];
        }
    }

    private void ensureAnimating() {
        if (animating) return;
        animating = true;
        lastFrameMs = SystemClock.uptimeMillis();
        postOnAnimation(animRunnable);
    }

    private void stepPhysics() {
        long now = SystemClock.uptimeMillis();
        float dt = (now - lastFrameMs) / 1000f;
        lastFrameMs = now;
        if (dt < 0.004f) dt = 0.016f;
        if (dt > 0.033f) dt = 0.033f;

        boolean allSlotsSettled = true;
        for (int i = 0; i < specs.size(); i++) {
            float tgt = (i == activeIndex) ? 1f : 0f;
            float force = (tgt - slotExpPos[i]) * SLOT_STIFFNESS - slotExpVel[i] * SLOT_DAMPING;
            slotExpVel[i] += force * dt;
            slotExpPos[i] += slotExpVel[i] * dt;
            if (Math.abs(tgt - slotExpPos[i]) < 0.0015f && Math.abs(slotExpVel[i]) < 0.005f) {
                slotExpPos[i] = tgt;
                slotExpVel[i] = 0f;
            } else {
                allSlotsSettled = false;
            }
        }
        computeSlotLayout();

        float indForce = (indicatorTarget - indicatorPos) * IND_STIFFNESS - indicatorVel * IND_DAMPING;
        indicatorVel += indForce * dt;
        indicatorPos += indicatorVel * dt;
        boolean indSettled = Math.abs(indicatorTarget - indicatorPos) < 0.0015f && Math.abs(indicatorVel) < 0.005f;
        if (indSettled) {
            indicatorPos = indicatorTarget;
            indicatorVel = 0f;
        }

        float dimDiff = scrollDimTarget - scrollDimPos;
        boolean dimSettled;
        if (Math.abs(dimDiff) < 0.004f) {
            scrollDimPos = scrollDimTarget;
            dimSettled = true;
        } else {
            float rate = (scrollDimTarget < scrollDimPos) ? 14f : 7f;
            scrollDimPos += dimDiff * Math.min(1f, rate * dt);
            dimSettled = false;
        }

        invalidate();

        if (!allSlotsSettled || !indSettled || !dimSettled) {
            postOnAnimation(animRunnable);
        } else {
            animating = false;
        }
    }

    @Override
    public void onEntityChanged(String entityId, EntityState state) {
        if (refreshPending) return;
        refreshPending = true;
        post(refreshDotsRunnable);
    }

    private boolean refreshActiveDots() {
        boolean changed = false;
        for (int i = 0; i < specs.size(); i++) {
            boolean active = false;
            for (String eid : specs.get(i).activeEntityIds) {
                EntityState st = store.get(eid);
                if (isEntityConsideredActive(st)) {
                    active = true;
                    break;
                }
            }
            if (tabActive[i] != active) {
                tabActive[i] = active;
                changed = true;
            }
        }
        return changed;
    }

    private static boolean isEntityConsideredActive(EntityState st) {
        if (st == null || st.isUnavailable()) return false;
        if ("media_player".equals(st.domain)) {
            return "playing".equalsIgnoreCase(st.state)
                    || "buffering".equalsIgnoreCase(st.state)
                    || "on".equalsIgnoreCase(st.state);
        }
        return st.isOn();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (specs.isEmpty()) return;

        float pLeft = padL;
        float pTop = padT;
        float pRight = Math.min(getWidth() - 2f, padL + pillW);
        float pBottom = padT + pillH;
        float radius = pillH * 0.5f;

        // 1. Subtle single-pass drop shadow
        float spread = 0.8f * density;
        shadowRect.set(pLeft - spread, pTop + 2.5f * density, pRight + spread, pBottom + 2.5f * density);
        shadowPaint.setColor(withAlpha(Theme.NAV_SHADOW, scrollDimPos));
        canvas.drawRoundRect(shadowRect, radius + spread, radius + spread, shadowPaint);

        // 2. Single-pass translucent frosted glass body (zero clipPath, zero FBO)
        pillRect.set(pLeft, pTop, pRight, pBottom);
        ensureGlassShaders(pTop, pBottom);
        int dimA = Math.round(255f * scrollDimPos);
        glassBgPaint.setShader(cachedBaseShader);
        glassBgPaint.setAlpha(dimA);
        canvas.drawRoundRect(pillRect, radius, radius, glassBgPaint);

        // 3. Sliding active pill indicator + dynamic icon/label slots
        drawActiveIndicator(canvas, pTop, pBottom, scrollDimPos);
        drawTabs(canvas, pTop, pBottom, scrollDimPos);

        // 4. Crisp 1dp top-lit glass rim border
        float halfStroke = rimStrokeW * 0.5f;
        rimRect.set(pLeft + halfStroke, pTop + halfStroke, pRight - halfStroke, pBottom - halfStroke);
        rimStrokePaint.setShader(cachedRimShader);
        rimStrokePaint.setAlpha(dimA);
        canvas.drawRoundRect(rimRect, Math.max(0f, radius - halfStroke), Math.max(0f, radius - halfStroke), rimStrokePaint);

        // 5. visionOS radial touch illumination
        glassTouch.draw(canvas, pillRect, radius);
    }

    private void ensureGlassShaders(float pTop, float pBottom) {
        if (cachedBaseShader != null) return;
        cachedBaseShader = new LinearGradient(
                0f, pTop, 0f, pBottom,
                Theme.NAV_BG_TOP, Theme.NAV_BG_BOT,
                Shader.TileMode.CLAMP
        );
        cachedRimShader = new LinearGradient(
                0f, pTop, 0f, pBottom,
                new int[]{Theme.NAV_BORDER_TOP, Theme.NAV_BORDER, Theme.NAV_BORDER_BOT},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        );
    }

    private void drawActiveIndicator(Canvas canvas, float pTop, float pBottom, float dimAlpha) {
        int n = specs.size();
        float iTop = pTop + innerPadV;
        float iBottom = pBottom - innerPadV;
        float iR = (iBottom - iTop) * 0.5f;

        float clampedInd = clamp(indicatorPos, 0f, Math.max(0, n - 1));
        int lo = (int) Math.floor(clampedInd);
        int hi = Math.min(n - 1, lo + 1);
        float frac = clampedInd - lo;

        float loL = slotLefts[lo];
        float loR = loL + slotWidths[lo];
        float hiL = slotLefts[hi];
        float hiR = hiL + slotWidths[hi];

        float minL = padL + innerPadH;
        float maxR = padL + pillW - innerPadH;
        float iLeft = Math.max(minL, loL + (hiL - loL) * frac + 1f * density);
        float iRight = Math.min(maxR, loR + (hiR - loR) * frac - 1f * density);

        if (lastIndTop != iTop || cachedIndShader == null) {
            lastIndTop = iTop;
            cachedIndShader = new LinearGradient(
                    0f, iTop, 0f, iBottom,
                    Theme.NAV_ACTIVE_BG_TOP, Theme.NAV_ACTIVE_BG_BOT,
                    Shader.TileMode.CLAMP
            );
            cachedIndRimShader = new LinearGradient(
                    0f, iTop, 0f, iBottom,
                    Theme.NAV_ACTIVE_BORDER, Theme.NAV_ACTIVE_BORDER_BOT,
                    Shader.TileMode.CLAMP
            );
        }

        int aInt = Math.round(255f * dimAlpha);
        indRect.set(iLeft, iTop, iRight, iBottom);
        indicatorPaint.setShader(cachedIndShader);
        indicatorPaint.setAlpha(aInt);
        canvas.drawRoundRect(indRect, iR, iR, indicatorPaint);

        float halfS = rimStrokeW * 0.5f;
        indRimRect.set(iLeft + halfS, iTop + halfS, iRight - halfS, iBottom - halfS);
        indicatorRimPaint.setShader(cachedIndRimShader);
        indicatorRimPaint.setAlpha(aInt);
        canvas.drawRoundRect(indRimRect, Math.max(0f, iR - halfS), Math.max(0f, iR - halfS), indicatorRimPaint);
    }

    private void drawTabs(Canvas canvas, float pTop, float pBottom, float dimAlpha) {
        float cy = (pTop + pBottom) * 0.5f;
        float iconGap = 5.0f * density;
        float dotSz = 4.5f * density;
        float dotGap = 4.5f * density;

        textPaint.setTypeface(tabSelectedTf);

        for (int i = 0; i < specs.size(); i++) {
            TabSpec sp = specs.get(i);
            float exp = clamp(slotExpPos[i], 0f, 1f);
            float slotL = slotLefts[i];
            float slotW = slotWidths[i];
            float slotCx = slotL + slotW * 0.5f;
            boolean hasActive = tabActive[i];

            float labelW = (sp.title != null) ? textPaint.measureText(sp.title) : 0f;
            float shiftLeft = (iconGap + labelW + (hasActive ? (dotGap + dotSz) : 0f)) * 0.5f * exp;
            float iconCx = slotCx - shiftLeft;

            int blendedColor = MotionHelper.lerpArgb(Theme.NAV_TEXT_INACTIVE, Theme.NAV_TEXT_ACTIVE, exp);
            if (tabIsColor[i]) {
                iconPaint.setColor(0xFFFFFFFF);
                iconPaint.setAlpha(Math.round((195f + 60f * exp) * dimAlpha));
                MdiIcons.drawBitmapCentered(canvas, tabIcons[i], iconCx, cy, iconPaint);
                iconPaint.setAlpha(255);
            } else {
                iconPaint.setColor(withAlpha(blendedColor, dimAlpha));
                MdiIcons.drawAlphaBitmap(canvas, tabIcons[i], iconCx, cy, iconPaint);
            }

            float labelAlpha = clamp((exp - 0.30f) / 0.50f, 0f, 1f);
            if (labelAlpha > 0.01f && sp.title != null) {
                int save = canvas.save();
                canvas.clipRect(slotL + 2f * density, pTop, slotL + slotW - 2f * density, pBottom);

                float textX = iconCx + iconSz * 0.5f + iconGap;
                float textY = cy - (textPaint.ascent() + textPaint.descent()) * 0.5f;
                textPaint.setColor(withAlpha(blendedColor, labelAlpha * dimAlpha));
                canvas.drawText(sp.title, textX, textY, textPaint);

                if (hasActive) {
                    dotPaint.setColor(withAlpha(Theme.NAV_DOT_ON_ACTIVE_PILL, labelAlpha * dimAlpha));
                    float dotCx = textX + labelW + dotGap + dotSz * 0.5f;
                    canvas.drawCircle(dotCx, cy, dotSz * 0.5f, dotPaint);
                }
                canvas.restoreToCount(save);
            }

            if (hasActive) {
                float cornerDotAlpha = clamp(1f - exp * 2.2f, 0f, 1f) * dimAlpha;
                if (cornerDotAlpha > 0.01f) {
                    dotPaint.setColor(withAlpha(Theme.NAV_DOT_ACTIVE, cornerDotAlpha));
                    float dotCx = iconCx + 8.5f * density;
                    float dotCy = cy - 7.0f * density;
                    canvas.drawCircle(dotCx, dotCy, dotSz * 0.5f, dotPaint);
                }
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (specs.isEmpty()) return false;

        int action = ev.getActionMasked();
        float x = ev.getX();
        float y = ev.getY();
        float slop = 6f * density;

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                boolean inPill = x >= (padL - slop)
                        && x <= (padL + pillW + slop)
                        && y >= (padT - slop)
                        && y <= (padT + pillH + slop);
                if (!inPill) {
                    downInside = false;
                    return false;
                }
                downInside = true;
                handler.removeCallbacks(restoreOpacityRunnable);
                scrollDimTarget = 1f;
                ensureAnimating();
                glassTouch.onDown(x, y);
                return true;

            case MotionEvent.ACTION_MOVE:
                if (downInside) {
                    glassTouch.onMove(x, y);
                }
                return downInside;

            case MotionEvent.ACTION_UP:
                if (!downInside) return false;
                downInside = false;
                glassTouch.onUp();
                boolean insideY = y >= (padT - 14f * density) && y <= (padT + pillH + 14f * density);
                boolean insideX = x >= (padL - 10f * density) && x <= (padL + pillW + 10f * density);
                if (!insideX || !insideY) {
                    return true;
                }

                int hitIdx = specs.size() - 1;
                for (int i = 0; i < specs.size(); i++) {
                    if (x <= slotLefts[i] + slotWidths[i]) {
                        hitIdx = i;
                        break;
                    }
                }
                if (hitIdx < 0) hitIdx = 0;

                if (hitIdx == activeIndex) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (listener != null) {
                        listener.onTabReselected(activeIndex);
                    }
                } else {
                    activeIndex = hitIdx;
                    indicatorTarget = hitIdx;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    ensureAnimating();
                    if (listener != null) {
                        listener.onTabSelected(hitIdx);
                    }
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                downInside = false;
                glassTouch.onCancel();
                return false;
        }
        return downInside;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int withAlpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xFF) * clamp(factor, 0f, 1f));
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
