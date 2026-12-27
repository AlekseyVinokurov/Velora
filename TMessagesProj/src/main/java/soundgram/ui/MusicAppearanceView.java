package soundgram.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.Components.ColorPicker;
import org.telegram.ui.Components.LayoutHelper;

/** Appearance controls embedded in the existing music settings screen. */
public final class MusicAppearanceView extends LinearLayout {
    private static final int[] PRESET_LABELS = {R.string.sg_appearance_aurora, R.string.sg_appearance_indigo,
            R.string.sg_appearance_amethyst, R.string.sg_appearance_sapphire, R.string.sg_appearance_emerald,
            R.string.sg_appearance_amber, R.string.sg_appearance_monochrome};

    public MusicAppearanceView(Context context, BaseFragment fragment) {
        super(context);
        setOrientation(VERTICAL);
        int padding = AndroidUtilities.dp(SoundGramDesignTokens.SPACE_LG);
        setPadding(padding, padding, padding, padding);
        SoundGramDesignTokens.background(this, SoundGramDesignTokens::makeCardDrawable);
        TextView title = label(R.string.sg_appearance_title, SoundGramDesignTokens.TYPE_SECTION);
        title.setTypeface(AndroidUtilities.bold());
        addView(title);
        TextView hint = label(R.string.sg_appearance_hint, SoundGramDesignTokens.TYPE_CAPTION);
        SoundGramDesignTokens.text(hint, SoundGramDesignTokens.TextRole.SECONDARY);
        addView(hint);
        TextView surfaces = label(R.string.sg_appearance_surfaces, SoundGramDesignTokens.TYPE_BODY);
        SoundGramDesignTokens.text(surfaces, SoundGramDesignTokens.TextRole.SECONDARY);
        addView(surfaces);
        for (MusicPalette.Preset preset : MusicPalette.Preset.values()) addPreset(preset);
        TextView custom = action(R.string.sg_appearance_custom, () -> showPicker(fragment));
        SoundGramDesignTokens.refreshWithTheme(custom, () -> {
            boolean selected = "CUSTOM".equals(MusicAppearance.selected());
            custom.setSelected(selected);
            custom.setText(LocaleController.getString(R.string.sg_appearance_custom) + (selected ? " ✓" : ""));
        });
        addView(custom);
        Switch dynamic = new Switch(context);
        dynamic.setText(LocaleController.getString(R.string.sg_appearance_dynamic));
        dynamic.setTextSize(SoundGramDesignTokens.TYPE_BODY);
        dynamic.setPadding(0, padding, 0, padding);
        dynamic.setChecked(MusicAppearance.isDynamic());
        SoundGramDesignTokens.text(dynamic, SoundGramDesignTokens.TextRole.PRIMARY);
        dynamic.setOnClickListener(v -> MusicAppearance.dynamic(dynamic.isChecked()));
        SoundGramDesignTokens.refreshWithTheme(dynamic, () -> {
            dynamic.setChecked(MusicAppearance.isDynamic());
            dynamic.setThumbTintList(ColorStateList.valueOf(SoundGramDesignTokens.COLOR_CONTROL));
            dynamic.setTrackTintList(ColorStateList.valueOf(SoundGramDesignTokens.COLOR_SELECTION));
        });
        addView(dynamic);
        addView(action(R.string.sg_appearance_reset, MusicAppearance::reset));
    }

    private TextView label(int resource, int size) {
        TextView view = new TextView(getContext());
        view.setText(LocaleController.getString(resource));
        view.setTextSize(size);
        view.setTypeface(AndroidUtilities.getTypeface(SoundGramDesignTokens.FONT_BODY));
        SoundGramDesignTokens.text(view, SoundGramDesignTokens.TextRole.PRIMARY);
        return view;
    }

    private TextView action(int resource, Runnable action) {
        TextView view = label(resource, SoundGramDesignTokens.TYPE_BODY);
        view.setMinHeight(AndroidUtilities.dp(48));
        view.setGravity(Gravity.CENTER_VERTICAL);
        SoundGramDesignTokens.text(view, SoundGramDesignTokens.TextRole.ACCENT);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void addPreset(MusicPalette.Preset preset) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        RadioButton option = new RadioButton(getContext());
        option.setText(LocaleController.getString(PRESET_LABELS[preset.ordinal()]));
        option.setTextSize(SoundGramDesignTokens.TYPE_BODY);
        option.setMinHeight(AndroidUtilities.dp(48));
        SoundGramDesignTokens.text(option, SoundGramDesignTokens.TextRole.PRIMARY);
        option.setOnClickListener(v -> MusicAppearance.select(preset));
        SoundGramDesignTokens.refreshWithTheme(option, () -> {
            option.setChecked(preset.name().equals(MusicAppearance.selected()));
            option.setButtonTintList(ColorStateList.valueOf(SoundGramDesignTokens.COLOR_CONTROL));
        });
        row.addView(option, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        android.view.View preview = new android.view.View(getContext());
        preview.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        SoundGramDesignTokens.background(preview, () -> {
            GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{MusicAppearance.palette().background, MusicAppearance.palette().surface, preset.color});
            drawable.setCornerRadius(AndroidUtilities.dp(SoundGramDesignTokens.RADIUS_CONTROL));
            return drawable;
        });
        row.addView(preview, LayoutHelper.createLinear(64, 28));
        addView(row);
    }

    private void showPicker(BaseFragment fragment) {
        final int[] draft = {MusicAppearance.selectedColor()};
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(VERTICAL);
        ColorPicker picker = new ColorPicker(getContext(), false, (color, num, applyNow) -> draft[0] = color);
        picker.setResourcesProvider(fragment.getResourceProvider());
        picker.setType(-1, false, 1, 1, false, 0, false);
        picker.setColor(draft[0], 0);
        content.addView(picker, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 300));
        BottomSheet sheet = new BottomSheet.Builder(getContext())
                .setTitle(LocaleController.getString(R.string.sg_appearance_custom)).setCustomView(content).create();
        content.addView(action(R.string.sg_appearance_apply, () -> { MusicAppearance.custom(draft[0]); sheet.dismiss(); }));
        content.addView(action(R.string.sg_appearance_cancel, sheet::dismiss));
        fragment.showDialog(sheet);
    }
}
