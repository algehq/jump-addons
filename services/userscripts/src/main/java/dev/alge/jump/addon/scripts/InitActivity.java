package dev.alge.jump.addon.scripts;

import android.app.Activity;
import android.os.Bundle;

/** Tiny no-UI activity used to initialize the add-on package before binding its service. */
public class InitActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        finish();
    }
}
