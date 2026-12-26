package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.widget.ImageView;
import androidx.appcompat.app.AppCompatActivity;
import com.bumptech.glide.Glide;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.social.CommunityClient;

/** Start-up entry. Guest mode opens the existing local application without an online session. */
public final class WelcomeActivity extends AppCompatActivity {
    private static final String ENTRY_CHOSEN = "entry_mode_chosen";

    public static boolean entryChosen(Context context) {
        return Stores.get(context).preferences.getBoolean(ENTRY_CHOSEN, false);
    }

    public static void enter(Context context) {
        Stores.get(context).preferences.edit().putBoolean(ENTRY_CHOSEN, true).apply();
        context.startActivity(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        if (context instanceof android.app.Activity activity) activity.finish();
    }

    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        CommunityClient client = new CommunityClient(this);
        if (!getIntent().getBooleanExtra("choose", false) && (entryChosen(this) || client.signedIn())) {
            enter(this);
            return;
        }
        setContentView(R.layout.activity_welcome);
        PhotoViews.inset(findViewById(R.id.welcome_root));
        cover(R.id.welcome_left, "demo/field.jpg");
        cover(R.id.welcome_right, "demo/street.jpg");
        cover(R.id.welcome_center, "demo/coast.jpg");
        findViewById(R.id.welcome_login).setOnClickListener(v -> {
            startActivity(new Intent(this, OnlineCommunityActivity.class).putExtra("entry_login", true));
        });
        findViewById(R.id.welcome_guest).setOnClickListener(v -> {
            if (client.signedIn()) client.clearSession();
            enter(this);
        });
    }

    private void cover(int id, String asset) {
        ImageView image = findViewById(id);
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(0xffeceef1); outline.setCornerRadius(18 * getResources().getDisplayMetrics().density);
        image.setBackground(outline); image.setClipToOutline(true);
        Glide.with(this).load("file:///android_asset/" + asset).centerCrop().into(image);
    }
}
