package com.jeffarese.rexmobile.terminal.view;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;

import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The pictures programs show with the Kitty graphics protocol, such as Codex's, drawn over the rows they cover.
 * <p>
 * libghostty-vt keeps each image and works out where it goes, in the cells and pixels of the server's terminal. They
 * are drawn scaled from its cells to this view's, so an image covers the same cells as it does on the desktop.
 * <p>
 * An image's pixels become a {@link Bitmap} once for each version of them, kept by its generation, which libghostty-vt
 * never gives twice, not even in another terminal: a frame in which images only move doesn't read them again.
 */
final class TerminalImages {

    private static final int FIELDS = TerminalEmulator.IMAGE_FIELDS;
    /** Bitmaps kept for the images drawn lately, at most about this many bytes of them. */
    private static final long KEPT_BYTES = 48L * 1024 * 1024;

    private long[] mImages = new long[FIELDS * 4];
    private int mCount;
    /** The images in the order they're drawn: by layer, then by z-index, lower first. */
    private int[] mOrder = new int[4];
    private final LinkedHashMap<Long, Bitmap> mBitmaps = new LinkedHashMap<>(16, 0.75f, true);
    private long mBytes;
    private long mNextFrameAt = -1;
    private final Rect mSource = new Rect();
    private final RectF mDestination = new RectF();
    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    /** Read the images over rows [top, end) for a frame, moving animations on first. Returns how many there are. */
    int read(TerminalEmulator emulator, int top, int end) {
        mNextFrameAt = emulator.animateImages(SystemClock.uptimeMillis());
        int n;
        while ((n = emulator.readImages(top, end - top, mImages)) < 0) mImages = new long[-n * FIELDS];
        mCount = n;
        if (mOrder.length < n) mOrder = new int[Math.max(n, 2 * mOrder.length)];
        for (int i = 0; i < n; i++) {
            int j = i;
            for (; j > 0 && drawnAfter(mOrder[j - 1], i); j--) mOrder[j] = mOrder[j - 1];
            mOrder[j] = i;
        }
        return n;
    }

    private boolean drawnAfter(int a, int b) {
        final long layerA = mImages[a * FIELDS + TerminalEmulator.IMAGE_LAYER], layerB = mImages[b * FIELDS + TerminalEmulator.IMAGE_LAYER];
        if (layerA != layerB) return layerA > layerB;
        return mImages[a * FIELDS + TerminalEmulator.IMAGE_Z] > mImages[b * FIELDS + TerminalEmulator.IMAGE_Z];
    }

    /**
     * Draw the images read that go under the text, before the rows are drawn, or those over it, after. The rows from
     * {@code topRow} are drawn as the renderer draws them, and an image partly outside them is cut off at their edges.
     */
    void draw(Canvas canvas, TerminalEmulator emulator, TerminalRenderer renderer, int topRow, int endRow, boolean overText) {
        final float cellWidth = renderer.mFontWidth;
        final int cellHeight = renderer.mFontLineSpacing;
        // From the terminal's pixels to the view's, cell for cell.
        final float scaleX = cellWidth / Math.max(1, emulator.getCellWidthPixels());
        final float scaleY = (float) cellHeight / Math.max(1, emulator.getCellHeightPixels());
        final float firstRowTop = renderer.mFontLineSpacingAndAscent;
        boolean clipped = false;
        for (int k = 0; k < mCount; k++) {
            final int i = mOrder[k] * FIELDS;
            if ((mImages[i + TerminalEmulator.IMAGE_LAYER] == TerminalEmulator.IMAGE_LAYER_ABOVE_TEXT) != overText) continue;
            final float left = mImages[i + TerminalEmulator.IMAGE_COLUMN] * cellWidth + mImages[i + TerminalEmulator.IMAGE_OFFSET_X] * scaleX;
            final float top = firstRowTop + (mImages[i + TerminalEmulator.IMAGE_ROW] - topRow) * cellHeight
                + mImages[i + TerminalEmulator.IMAGE_OFFSET_Y] * scaleY;
            mDestination.set(left, top, left + mImages[i + TerminalEmulator.IMAGE_WIDTH] * scaleX,
                top + mImages[i + TerminalEmulator.IMAGE_HEIGHT] * scaleY);
            final long sourceX = mImages[i + TerminalEmulator.IMAGE_SOURCE_X], sourceY = mImages[i + TerminalEmulator.IMAGE_SOURCE_Y];
            final long sourceWidth = mImages[i + TerminalEmulator.IMAGE_SOURCE_WIDTH], sourceHeight = mImages[i + TerminalEmulator.IMAGE_SOURCE_HEIGHT];
            if (mDestination.isEmpty() || sourceWidth <= 0 || sourceHeight <= 0) continue;
            final Bitmap bitmap = bitmap(emulator, (int) mImages[i + TerminalEmulator.IMAGE_ID], mImages[i + TerminalEmulator.IMAGE_GENERATION]);
            if (bitmap == null) continue;
            if (!clipped) {
                canvas.save();
                canvas.clipRect(0, firstRowTop, emulator.mColumns * cellWidth, firstRowTop + (endRow - topRow) * cellHeight);
                clipped = true;
            }
            mSource.set((int) sourceX, (int) sourceY, (int) (sourceX + sourceWidth), (int) (sourceY + sourceHeight));
            canvas.drawBitmap(bitmap, mSource, mDestination, mPaint);
        }
        if (clipped) canvas.restore();
    }

    /** The bitmap of an image's pixels as they are at {@code generation}, or null if they can't be read. */
    private Bitmap bitmap(TerminalEmulator emulator, int id, long generation) {
        final Bitmap kept = mBitmaps.get(generation);
        if (kept != null) return kept;
        final long size = emulator.getImageSize(id);
        final int width = (int) (size >>> 32), height = (int) size;
        if (width <= 0 || height <= 0 || (long) width * height > Integer.MAX_VALUE) return null;
        final Bitmap bitmap;
        try {
            final int[] argb = new int[width * height];
            // Another version than the one placed, as when an animation moved on since: the next frame draws it.
            if (emulator.readImagePixels(id, argb) != generation) return null;
            bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return null;
        }
        mBitmaps.put(generation, bitmap);
        mBytes += bitmap.getByteCount();
        // Past the bytes kept, the bitmaps drawn longest ago go, never the one just made.
        final Iterator<Map.Entry<Long, Bitmap>> eldest = mBitmaps.entrySet().iterator();
        while (mBytes > KEPT_BYTES && mBitmaps.size() > 1) {
            mBytes -= eldest.next().getValue().getByteCount();
            eldest.remove();
        }
        return bitmap;
    }

    /** When an animated image's next frame is due, in {@code SystemClock.uptimeMillis()}, or -1 if none is playing. */
    long nextFrameAt() {
        return mNextFrameAt;
    }

    /** Let go of every bitmap, for a view that doesn't show: they are made again when it draws. */
    void dropBitmaps() {
        mBitmaps.clear();
        mBytes = 0;
    }

    /** Bitmaps kept, for tests. */
    int bitmapsKept() {
        return mBitmaps.size();
    }
}
