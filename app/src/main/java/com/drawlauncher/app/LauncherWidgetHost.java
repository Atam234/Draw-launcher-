package com.drawlauncher.app;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Hosts app widgets on the Home screen. */
final class LauncherWidgetHost extends AppWidgetHost {

    static final int HOST_ID = 2048;

    LauncherWidgetHost(Context context) {
        super(context, HOST_ID);
    }

    @Override
    protected AppWidgetHostView onCreateView(Context context, int appWidgetId,
                                             AppWidgetProviderInfo appWidget) {
        return new WidgetView(context);
    }

    /** A widget view that also reports a long press (to move, resize or remove it). */
    static final class WidgetView extends AppWidgetHostView {
        Runnable onLongPress;
        private final int slop;
        private float downX, downY;
        private boolean fired;
        private final Runnable check = () -> {
            fired = true;
            if (onLongPress != null) onLongPress.run();
        };

        WidgetView(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    fired = false;
                    downX = ev.getX();
                    downY = ev.getY();
                    removeCallbacks(check);
                    postDelayed(check, ViewConfiguration.getLongPressTimeout());
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(ev.getX() - downX) > slop || Math.abs(ev.getY() - downY) > slop) {
                        removeCallbacks(check);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(check);
                    break;
            }
            if (fired) {
                // Stop the widget from seeing the rest of this touch.
                MotionEvent cancel = MotionEvent.obtain(ev);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                return true;
            }
            super.dispatchTouchEvent(ev);
            return true;
        }
    }
}
