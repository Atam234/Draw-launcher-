package com.drawlauncher.app;

import android.app.Activity;
import android.os.Bundle;

/** Invisible activity so the Quick Settings tile can start black screen mode. */
public class TrampolineActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (FloatingService.ACTION_BLACK_ON.equals(getIntent().getAction())) {
            FloatingService.blackScreen(this);
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
