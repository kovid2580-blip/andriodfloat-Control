package com.floatcontrol.security;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.floatcontrol.R;
import com.floatcontrol.utils.DeviceUtils;

import java.util.Arrays;

/**
 * Shared Keystore-backed PIN setup, verification-before-disable, and recovery dialogs.
 */
public final class PinUiHelper {

    private PinUiHelper() {
    }

    public static boolean attemptUnlock(
            Activity activity,
            PinManager pinManager,
            EditText etPinUnlock,
            TextView tvPinGateError,
            Runnable onUnlocked
    ) {
        char[] entered = extractPinChars(etPinUnlock);
        try {
            PinManager.VerificationResult result = pinManager.verifyPin(entered);
            clearEditText(etPinUnlock);
            if (result.status == PinManager.Status.SUCCESS) {
                tvPinGateError.setVisibility(View.GONE);
                if (onUnlocked != null) {
                    onUnlocked.run();
                }
                return true;
            } else if (result.status == PinManager.Status.LOCKED_OUT || result.retryAfterMs > 0L) {
                long secs = (result.retryAfterMs + 999L) / 1000L;
                tvPinGateError.setText(activity.getString(R.string.pin_err_locked_fmt, secs));
                tvPinGateError.setVisibility(View.VISIBLE);
            } else {
                tvPinGateError.setText(R.string.pin_err_invalid);
                tvPinGateError.setVisibility(View.VISIBLE);
            }
            return false;
        } finally {
            Arrays.fill(entered, (char) 0);
        }
    }

    public static void showSetupPinDialog(
            Activity activity,
            PinManager pinManager,
            Runnable onSuccess
    ) {
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = DeviceUtils.dpToPx(activity, 18);
        container.setPadding(pad, pad, pad, 0);

        final EditText etPin = createPinInput(activity, activity.getString(R.string.pin_setup_hint));
        final EditText etConfirm = createPinInput(activity, activity.getString(R.string.pin_confirm_hint));
        final TextView tvErr = new TextView(activity);
        tvErr.setTextColor(activity.getColor(R.color.accent_red));
        tvErr.setTextSize(12f);
        tvErr.setVisibility(View.GONE);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = DeviceUtils.dpToPx(activity, 10);
        container.addView(etPin);
        container.addView(etConfirm, lp);
        container.addView(tvErr, lp);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.pin_setup_title)
                .setView(container)
                .setPositiveButton(R.string.pin_btn_save, null)
                .setNegativeButton(R.string.pin_btn_cancel, null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] pin = extractPinChars(etPin);
            char[] confirm = extractPinChars(etConfirm);
            try {
                PinManager.VerificationResult res = pinManager.setupPin(pin, confirm);
                if (res.status == PinManager.Status.SUCCESS) {
                    clearEditText(etPin);
                    clearEditText(etConfirm);
                    Toast.makeText(activity, R.string.pin_toast_enabled, Toast.LENGTH_SHORT).show();
                    if (onSuccess != null) {
                        onSuccess.run();
                    }
                    dialog.dismiss();
                } else if (res.status == PinManager.Status.MISMATCH) {
                    tvErr.setText(R.string.pin_err_mismatch);
                    tvErr.setVisibility(View.VISIBLE);
                } else if (res.status == PinManager.Status.CRYPTO_ERROR) {
                    tvErr.setText(R.string.pin_err_crypto);
                    tvErr.setVisibility(View.VISIBLE);
                } else {
                    tvErr.setText(R.string.pin_err_format);
                    tvErr.setVisibility(View.VISIBLE);
                }
            } finally {
                Arrays.fill(pin, (char) 0);
                Arrays.fill(confirm, (char) 0);
            }
        }));
        dialog.show();
    }

    public static void showDisablePinDialog(
            Activity activity,
            PinManager pinManager,
            Runnable onSuccess
    ) {
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = DeviceUtils.dpToPx(activity, 18);
        container.setPadding(pad, pad, pad, 0);

        final EditText etCurrent = createPinInput(activity, activity.getString(R.string.pin_input_hint));
        final TextView tvErr = new TextView(activity);
        tvErr.setTextColor(activity.getColor(R.color.accent_red));
        tvErr.setTextSize(12f);
        tvErr.setVisibility(View.GONE);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = DeviceUtils.dpToPx(activity, 8);
        container.addView(etCurrent);
        container.addView(tvErr, lp);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.pin_disable_title)
                .setView(container)
                .setPositiveButton(R.string.pin_btn_disable, null)
                .setNegativeButton(R.string.pin_btn_cancel, null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] current = extractPinChars(etCurrent);
            try {
                PinManager.VerificationResult res = pinManager.disablePin(current);
                clearEditText(etCurrent);
                if (res.status == PinManager.Status.SUCCESS) {
                    Toast.makeText(activity, R.string.pin_toast_disabled, Toast.LENGTH_SHORT).show();
                    if (onSuccess != null) {
                        onSuccess.run();
                    }
                    dialog.dismiss();
                } else if (res.status == PinManager.Status.LOCKED_OUT || res.retryAfterMs > 0L) {
                    long secs = (res.retryAfterMs + 999L) / 1000L;
                    tvErr.setText(activity.getString(R.string.pin_err_locked_fmt, secs));
                    tvErr.setVisibility(View.VISIBLE);
                } else {
                    tvErr.setText(R.string.pin_err_invalid);
                    tvErr.setVisibility(View.VISIBLE);
                }
            } finally {
                Arrays.fill(current, (char) 0);
            }
        }));
        dialog.show();
    }

    public static void showPinRecoveryDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.pin_recovery_title)
                .setMessage(R.string.pin_recovery_message)
                .setPositiveButton(R.string.pin_recovery_ok, null)
                .show();
    }

    private static EditText createPinInput(Activity activity, String hint) {
        EditText editText = new EditText(activity);
        editText.setHint(hint);
        editText.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        editText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PinManager.MAX_PIN_LENGTH)});
        editText.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return editText;
    }

    private static char[] extractPinChars(EditText editText) {
        if (editText == null || editText.getText() == null) {
            return new char[0];
        }
        int len = editText.getText().length();
        char[] chars = new char[len];
        editText.getText().getChars(0, len, chars, 0);
        return chars;
    }

    private static void clearEditText(EditText editText) {
        if (editText != null && editText.getText() != null) {
            editText.getText().clear();
        }
    }
}
