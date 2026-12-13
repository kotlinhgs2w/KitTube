/*
 * KitsuTube (GPL-3.0). The code asked for on the way in.
 */
package cat.kitsune.tube;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class LockActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Style.themed(base));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (getActionBar() != null) getActionBar().hide();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setBackground(new Style.Page(this, Style.get(this)));
        TextView words = new TextView(this);
        words.setText("Введите код KitsuTube");
        words.setTextSize(20);
        words.setTextColor(Style.ink(this));
        words.setGravity(Gravity.CENTER);
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setGravity(Gravity.CENTER);
        code.setTextSize(28);
        code.setTextColor(Style.ink(this));
        code.setContentDescription("Код");
        code.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable typed) {
                if (typed.length() >= 4 && Extras.checkPin(LockActivity.this, typed.toString())) {
                    Extras.locked = false;
                    finish();
                }
            }
        });
        page.addView(words);
        page.addView(code, new LinearLayout.LayoutParams(Math.round(Style.dp(this, 220)), -2));
        setContentView(page);
        code.requestFocus();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    /** Back leaves the app rather than the lock. */
    @Override
    public void onBackPressed() {
        moveTaskToBack(true);
    }
}
