package com.soscreate.ar;
import android.view.Surface;
interface IVrPanelHost {
    void destroy() = 16777114;
    int createDisplay(String name, int width, int height, int densityDpi, in Surface surface) = 1;
    String lastError() = 2;
    String launch(int displayId, String packageName, String activityName) = 3;
    String injectTouch(int displayId, int action, float x, float y, long downTime) = 4;
    void releaseDisplay(int displayId) = 5;
}
