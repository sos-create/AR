package com.soscreate.ar;
import android.view.Surface;
interface IVrPanelHost {
    void destroy() = 16777114;
    int createDisplay(String name, int width, int height, int densityDpi, in Surface surface);
    String lastError();
    String launch(int displayId, String packageName, String activityName);
    String injectTouch(int displayId, int action, float x, float y, long downTime);
    void releaseDisplay(int displayId);
}
