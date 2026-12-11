package com.jun1wata.astrocameravr;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;

import java.util.List;
import java.util.function.Consumer;

/** Reuses the reset row's measured slot and divides it into equal, independent click targets. */
@SuppressLint("ViewConstructor") // MainActivity creates the view with its required selection callback.
final class RoiButtons extends ViewGroup {
    private final Button slotMeasure;
    private List<RoiChoices.Option> choices = List.of();

    RoiButtons(Context context, Consumer<RoiChoices.Option> select) {
        super(context);
        // Use the original button's measurement without attaching a view for drawing or input.
        slotMeasure = new Button(context);
        slotMeasure.setText(R.string.roi_slot_measurement);
        slotMeasure.setTextSize(12);
        slotMeasure.setMinWidth(0);

        for (int i = 0; i < RoiChoices.BUTTON_COUNT; i++) {
            int index = i;
            Button button = new Button(context);
            button.setPadding(0, 0, 0, 0);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setSingleLine(false);
            button.setMaxLines(2);
            button.setIncludeFontPadding(false);
            button.setGravity(Gravity.CENTER);
            button.setTextColor(Color.WHITE);
            button.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, TypedValue.COMPLEX_UNIT_SP);
            button.setStateListAnimator(null);
            button.setBackgroundTintList(null);
            button.setBackground(background());
            button.setOnClickListener(view -> {
                if (index < choices.size()) select.accept(choices.get(index));
            });
            addView(button, new ViewGroup.LayoutParams(0, 0));
        }
    }

    void render(List<RoiChoices.Option> options, RoiChoices.Size requested, boolean selectable) {
        choices = options;
        for (int i = 0; i < getChildCount(); i++) {
            Button button = (Button) getChildAt(i);
            RoiChoices.Size size = RoiChoices.buttonSize(i, options);
            boolean selected = size != null && size.equals(requested);
            boolean enabled = RoiChoices.buttonEnabled(i, options, selectable);
            String text = RoiChoices.buttonText(size);
            if (!text.contentEquals(button.getText())) {
                button.setText(text);
                button.setContentDescription(size == null ? null : size.text());
            }
            button.setSelected(selected);
            button.setEnabled(enabled);
            button.setStateDescription(size == null ? null : selected ? AppText.get(R.string.selected) : AppText.get(R.string.not_selected));
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        slotMeasure.measure(widthSpec, heightSpec);
        int width = slotMeasure.getMeasuredWidth(), height = slotMeasure.getMeasuredHeight();
        setMeasuredDimension(width, height);
        int childWidth = MeasureSpec.makeMeasureSpec(RoiChoices.buttonWidth(width), MeasureSpec.EXACTLY);
        int childHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(childWidth, childHeight);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        for (int i = 0; i < getChildCount(); i++) {
            int x = RoiChoices.buttonLeft(width, i);
            getChildAt(i).layout(x, 0, x + RoiChoices.buttonWidth(width), height);
        }
    }

    private static RippleDrawable background() {
        var states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled, android.R.attr.state_selected}, tile(0xff314f72));
        states.addState(new int[]{-android.R.attr.state_enabled}, tile(0xff202631));
        states.addState(new int[]{android.R.attr.state_selected}, tile(0xff1565c0));
        states.addState(new int[0], tile(0xff343e4d));
        return new RippleDrawable(ColorStateList.valueOf(0x55ffffff), states, null);
    }

    private static GradientDrawable tile(int color) {
        var tile = new GradientDrawable();
        tile.setColor(color);
        tile.setStroke(1, 0xff10151c);
        return tile;
    }
}
