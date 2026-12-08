package com.floatcontrol.shared.movement;

/**
 * Immutable 2D movement bounds supporting both single-screen (origin 0,0) and
 * multi-monitor virtual desktop coordinate spaces (including negative offsets).
 */
public final class MovementBounds {

    public final float originX;
    public final float originY;
    public final float width;
    public final float height;
    public final float marginPx;
    public final float minX;
    public final float maxX;
    public final float minY;
    public final float maxY;

    public MovementBounds(float originX, float originY, float width, float height, float marginPx) {
        float safeOriginX = Float.isFinite(originX) ? originX : 0f;
        float safeOriginY = Float.isFinite(originY) ? originY : 0f;
        float safeWidth = (Float.isFinite(width) && width >= 2f) ? width : 2f;
        float safeHeight = (Float.isFinite(height) && height >= 2f) ? height : 2f;
        float requestedMargin = (Float.isFinite(marginPx) && marginPx >= 0f) ? marginPx : 0f;
        float maxSafeMargin = Math.max(0f, (Math.min(safeWidth, safeHeight) - 2f) * 0.45f);
        float effectiveMargin = Math.min(requestedMargin, maxSafeMargin);

        this.originX = safeOriginX;
        this.originY = safeOriginY;
        this.width = safeWidth;
        this.height = safeHeight;
        this.marginPx = effectiveMargin;
        this.minX = safeOriginX + effectiveMargin;
        this.maxX = Math.max(this.minX + 1f, safeOriginX + safeWidth - effectiveMargin);
        this.minY = safeOriginY + effectiveMargin;
        this.maxY = Math.max(this.minY + 1f, safeOriginY + safeHeight - effectiveMargin);
    }

    public static MovementBounds ofSize(float width, float height, float marginPx) {
        return new MovementBounds(0f, 0f, width, height, marginPx);
    }

    public float clampX(float x) {
        if (!Float.isFinite(x)) {
            return (minX + maxX) * 0.5f;
        }
        return Math.max(minX, Math.min(maxX, x));
    }

    public float clampY(float y) {
        if (!Float.isFinite(y)) {
            return (minY + maxY) * 0.5f;
        }
        return Math.max(minY, Math.min(maxY, y));
    }

    public boolean contains(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y)
                && x >= minX && x <= maxX
                && y >= minY && y <= maxY;
    }

    public float spanX() {
        return Math.max(1f, maxX - minX);
    }

    public float spanY() {
        return Math.max(1f, maxY - minY);
    }
}
