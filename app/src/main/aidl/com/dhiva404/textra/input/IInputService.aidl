package com.dhiva404.textra.input;

// Runs inside the process Shizuku starts for TEXTRA (shell identity). Only touch events are injected.
interface IInputService {
    // Reserved transaction id required by Shizuku for clean shutdown of the user service.
    void destroy() = 16777114;

    // action: MotionEvent action (already containing the pointer-index shift for POINTER_DOWN/UP).
    // ids/xs/ys: all pointers currently down, in pointer-index order.
    boolean injectTouch(int action, in int[] ids, in float[] xs, in float[] ys, long downTime, long eventTime) = 1;

    // Human readable result of the last failure (empty when none).
    String lastError() = 2;

    // Read-only frame timing of ONE app (fixed commands: dumpsys SurfaceFlinger --list / --latency <layer>).
    // Returns the raw latency table, or an empty string when no layer/data exists. pkg must be a plain package name.
    String surfaceLatency(String pkg) = 3;
}
