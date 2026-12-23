package net.kdt.pojavlaunch.customcontrols.handleview;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.kdt.SideDialogView;

import net.kdt.pojavlaunch.EfficientAndroidLWJGLKeycode;
import com.zhayi.qookix.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.colorselector.ColorSelector;
import net.kdt.pojavlaunch.customcontrols.ControlData;
import net.kdt.pojavlaunch.customcontrols.ControlDrawerData;
import net.kdt.pojavlaunch.customcontrols.ControlJoystickData;
import net.kdt.pojavlaunch.customcontrols.ControlStyleManager;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlDrawer;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;
import net.kdt.pojavlaunch.utils.interfaces.SimpleItemSelectedListener;
import net.kdt.pojavlaunch.utils.interfaces.SimpleSeekBarListener;
import net.kdt.pojavlaunch.utils.interfaces.SimpleTextWatcher;

import java.util.List;

public class EditControlSideDialog extends SideDialogView {

    private final Spinner[] mKeycodeSpinners = new Spinner[4];
    public boolean internalChanges = false; // True when we programmatically change stuff.
    private final View.OnLayoutChangeListener mLayoutChangedListener = new View.OnLayoutChangeListener() {
        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);

            internalChanges = true;
            int width = (int) (safeParseFloat(mWidthEditText.getText().toString()));

            if (width >= 0 && Math.abs(right - width) > 1) {
                mWidthEditText.setText(String.valueOf(right - left));
            }
            int height = (int) (safeParseFloat(mHeightEditText.getText().toString()));
            if (height >= 0 && Math.abs(bottom - height) > 1) {
                mHeightEditText.setText(String.valueOf(bottom - top));
            }

            internalChanges = false;
        }
    };
    private EditText mNameEditText, mWidthEditText, mHeightEditText;
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private Switch mToggleSwitch, mPassthroughSwitch, mSwipeableSwitch, mForwardLockSwitch, mAbsoluteTrackingSwitch;
    private Spinner mOrientationSpinner;
    private final TextView[] mKeycodeTextviews = new TextView[4];
    private SeekBar mStrokeWidthSeekbar, mCornerRadiusSeekbar, mAlphaSeekbar;
    private TextView mStrokePercentTextView, mCornerRadiusPercentTextView, mAlphaPercentTextView;
    private TextView mSelectBackgroundColor, mSelectStrokeColor, mSelectPressedColor, mGestureModeText;
    private ArrayAdapter<String> mAdapter;
    private List<String> mSpecialArray;
    private CheckBox mDisplayInGameCheckbox, mDisplayInMenuCheckbox;
    private ControlInterface mCurrentlyEditedButton;
    // Decorative textviews
    private TextView mOrientationTextView, mMappingTextView, mNameTextView,
            mCornerRadiusTextView, mVisibilityTextView, mSizeTextview, mSizeXTextView;

    // Color selector related stuff
    private ColorSelector mColorSelector;
    private final ViewGroup mParent;

    public EditControlSideDialog(Context context, ViewGroup parent) {
        super(context, parent, R.layout.dialog_control_button_setting);
        mParent = parent;
    }

    @Override
    protected void onInflate() {
        bindLayout();
        buildColorSelector();
        loadAdapter();
        setupRealTimeListeners();
        applyPanelTextStyle(mDialogContent);
    }

    /**
     * 统一属性面板里的文字样式。
     *
     * 这个面板是从 Pojav 继承来的，**几乎每个控件都没指定文字颜色**，全部落到主题默认色，
     * 在深色面板上表现为**看不清**（用户 2026-10-08 反馈：「背景是深色的，字儿也是黑色的」）。
     *
     * 三类分别处理：
     *
     * ① **标签 TextView**（名称 / 大小 / 按键映射 / 切换触发…）→ `qk_text_2`（浅灰，次要色）。
     * ② **EditText**（「右键」「168.0」这些**输入的值**）→ `qk_text_1`（近白，最亮）。
     *    ⚠️ 第一版我**把 EditText 排除在外**了，理由写的是「输入框颜色由主题给、本来就是亮的」——
     *    **这个判断是错的**：实测那些值同样是深色、一样看不清。输入框必须一起处理，
     *    顺带把 hint（占位符）设成三级色，否则「Button Name」那种提示也会是暗的。
     * ③ **关掉文本选择**（仅限非输入框）。这是覆盖在游戏画面上的编辑浮层，长按标签弹出
     *    系统的「复制 / 全选」菜单和选择手柄非常突兀；输入框当然要保留可选中/粘贴。
     */
    private static void applyPanelTextStyle(View root) {
        if (!(root instanceof ViewGroup)) {
            if (root instanceof EditText) {
                EditText et = (EditText) root;
                et.setTextColor(et.getContext().getColor(R.color.qk_text_1));
                et.setHintTextColor(et.getContext().getColor(R.color.qk_text_3));
                return;
            }
            if (root instanceof TextView) {
                TextView tv = (TextView) root;
                tv.setTextIsSelectable(false);
                // 用 Context.getColor（API 23+，本项目 minSdk 24），省掉 ContextCompat 依赖
                tv.setTextColor(tv.getContext().getColor(R.color.qk_text_2));
            }
            return;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            applyPanelTextStyle(group.getChildAt(i));
        }
    }

    @Override
    protected void onDestroy() {
        mColorSelector.disappear(true);
    }

    private void buildColorSelector() {
        mColorSelector = new ColorSelector(mParent.getContext(), mParent, null);
    }

    /**
     * Slide the layout into the visible screen area
     */
    public void appearColor(boolean fromRight, int color) {
        mColorSelector.show(fromRight, color == -1 ? Color.WHITE : color);
    }

    /**
     * Slide out the layout
     */
    public void disappearColor() {
        mColorSelector.disappear(false);
    }

    /**
     * Slide out the first visible layer.
     *
     * @return True if the last layer is disappearing
     */
    public boolean disappearLayer() {
        if (mColorSelector.isDisplaying()) {
            disappearColor();
            return false;
        } else {
            disappear(false);
            return true;
        }
    }

    /**
     * Switch the panels position if needed
     */
    public void adaptPanelPosition() {
        if (mDisplaying) {
            boolean isAtRight = mCurrentlyEditedButton.getControlView().getX() + mCurrentlyEditedButton.getControlView().getWidth() / 2f < currentDisplayMetrics.widthPixels / 2f;
            appear(isAtRight);
            if (mColorSelector.isDisplaying()) {
                Tools.runOnUiThread(() -> appearColor(isAtRight, mCurrentlyEditedButton.getProperties().bgColor));
            }
        }
    }

    public static void setPercentageText(TextView textView, int progress) {
        textView.setText(textView.getContext().getString(R.string.percent_format, progress));
    }

    /* LOADING VALUES */

    /**
     * Load values for basic control data
     */
    public void loadValues(ControlData data) {
        // 导入的颜色/圆角存在 appearance 里，先同步到旧字段，否则面板显示默认黑底
        data.appearanceToLegacy();
        setDefaultVisibilitySetting();
        mOrientationTextView.setVisibility(GONE); mOrientationSpinner.setVisibility(GONE);
        mForwardLockSwitch.setVisibility(GONE); mAbsoluteTrackingSwitch.setVisibility(GONE);

        mNameEditText.setText(data.name);
        mWidthEditText.setText(String.valueOf(Math.round(data.getWidth())));
        mHeightEditText.setText(String.valueOf(Math.round(data.getHeight())));

        mAlphaSeekbar.setProgress((int) (data.opacity * 100));
        mStrokeWidthSeekbar.setProgress((int) data.strokeWidth * 10);
        mCornerRadiusSeekbar.setProgress((int) data.cornerRadius);

        setPercentageText(mAlphaPercentTextView, (int) (data.opacity * 100));
        setPercentageText(mStrokePercentTextView, (int) data.strokeWidth * 10);
        setPercentageText(mCornerRadiusPercentTextView, (int) data.cornerRadius);
        ControlActionExtras.update(mGestureModeText, mCurrentlyEditedButton);

        mToggleSwitch.setChecked(data.isToggle); mPassthroughSwitch.setChecked(data.passThruEnabled); mSwipeableSwitch.setChecked(data.isSwipeable);

        mDisplayInGameCheckbox.setChecked(data.displayInGame);
        mDisplayInMenuCheckbox.setChecked(data.displayInMenu);

        // 槽位数按实际数据和 spinner 数量取较小值：导入的布局里 keycodes 可能不足 4 个
        // （也见过手改成 5 个以上），按下标硬取会越界崩在打开属性面板这一步。
        int[] keycodes = data.keycodes;
        int keycodeSlots = keycodes == null ? 0 : Math.min(keycodes.length, mKeycodeSpinners.length);
        for (int i = 0; i < keycodeSlots; i++) {
            if (keycodes[i] < 0) {
                mKeycodeSpinners[i].setSelection(keycodes[i] + mSpecialArray.size());
            } else {
                mKeycodeSpinners[i].setSelection(EfficientAndroidLWJGLKeycode.getIndexByValue(keycodes[i]) + mSpecialArray.size());
            }
        }
    }

    /**
     * Load values for extended control data
     */
    public void loadValues(ControlDrawerData data) {
        loadValues(data.properties);

        mOrientationSpinner.setSelection(
                ControlDrawerData.orientationToInt(data.orientation));

        mMappingTextView.setVisibility(GONE);
        for (int i = 0; i < mKeycodeSpinners.length; i++) {
            mKeycodeSpinners[i].setVisibility(GONE);
            mKeycodeTextviews[i].setVisibility(GONE);
        }

        mOrientationTextView.setVisibility(VISIBLE);
        mOrientationSpinner.setVisibility(VISIBLE);

        mSwipeableSwitch.setVisibility(View.GONE); mPassthroughSwitch.setVisibility(View.GONE);
        mToggleSwitch.setVisibility(View.GONE);
    }

    /** Load values for the joystick */
    public void loadJoystickValues(ControlJoystickData data) {
        loadValues(data);

        mMappingTextView.setVisibility(GONE);
        for (int i = 0; i < mKeycodeSpinners.length; i++) {
            mKeycodeSpinners[i].setVisibility(GONE);
            mKeycodeTextviews[i].setVisibility(GONE);
        }

        mNameTextView.setVisibility(GONE);
        mNameEditText.setVisibility(GONE);

        mCornerRadiusTextView.setVisibility(GONE); mCornerRadiusSeekbar.setVisibility(GONE);
        mCornerRadiusPercentTextView.setVisibility(GONE);

        mSwipeableSwitch.setVisibility(View.GONE); mPassthroughSwitch.setVisibility(View.GONE);
        mToggleSwitch.setVisibility(View.GONE);

        mForwardLockSwitch.setVisibility(VISIBLE); mForwardLockSwitch.setChecked(data.forwardLock);
        mAbsoluteTrackingSwitch.setVisibility(VISIBLE); mAbsoluteTrackingSwitch.setChecked(data.absolute);
    }

    /**
     * Load values for sub buttons
     */
    public void loadSubButtonValues(ControlData data, ControlDrawerData.Orientation drawerOrientation) {
        loadValues(data);

        // Size linked to the parent drawer depending on the drawer settings
        if(drawerOrientation != ControlDrawerData.Orientation.FREE){
            mSizeTextview.setVisibility(GONE);
            mSizeXTextView.setVisibility(GONE);
            mWidthEditText.setVisibility(GONE);
            mHeightEditText.setVisibility(GONE);
        }

        // No conditional, already depends on the parent drawer visibility
        mVisibilityTextView.setVisibility(GONE);
        mDisplayInMenuCheckbox.setVisibility(GONE);
        mDisplayInGameCheckbox.setVisibility(GONE);
    }

    private void loadAdapter() {
        //Initialize adapter for keycodes
        mAdapter = new ArrayAdapter<>(mDialogContent.getContext(), R.layout.item_centered_textview);
        mSpecialArray = ControlData.buildSpecialButtonArray(mDialogContent.getContext());

        mAdapter.addAll(mSpecialArray);
        mAdapter.addAll(EfficientAndroidLWJGLKeycode.generateKeyName());
        mAdapter.setDropDownViewResource(android.R.layout.simple_list_item_single_choice);

        for (Spinner spinner : mKeycodeSpinners) {
            spinner.setAdapter(mAdapter);
        }

        // Orientation spinner
        ArrayAdapter<ControlDrawerData.Orientation> adapter = new ArrayAdapter<>(mDialogContent.getContext(), android.R.layout.simple_spinner_item);
        adapter.addAll(ControlDrawerData.getOrientations());
        adapter.setDropDownViewResource(android.R.layout.simple_list_item_single_choice);

        mOrientationSpinner.setAdapter(adapter);
    }

    private void setDefaultVisibilitySetting() {
        for (int i = 0; i < ((ViewGroup)mDialogContent).getChildCount(); ++i) {
            ((ViewGroup)mDialogContent).getChildAt(i).setVisibility(VISIBLE);
        }
        for(Spinner s : mKeycodeSpinners) {
            s.setVisibility(View.INVISIBLE);
        }
    }

    private void bindLayout() {
        mNameEditText = mDialogContent.findViewById(R.id.editName_editText);
        mWidthEditText = mDialogContent.findViewById(R.id.editSize_editTextX);
        mHeightEditText = mDialogContent.findViewById(R.id.editSize_editTextY);
        mToggleSwitch = mDialogContent.findViewById(R.id.checkboxToggle);
        mPassthroughSwitch = mDialogContent.findViewById(R.id.checkboxPassThrough);
        mSwipeableSwitch = mDialogContent.findViewById(R.id.checkboxSwipeable);
        mForwardLockSwitch = mDialogContent.findViewById(R.id.checkboxForwardLock);
        mAbsoluteTrackingSwitch = mDialogContent.findViewById(R.id.checkboxAbsoluteFingerTracking);
        mKeycodeSpinners[0] = mDialogContent.findViewById(R.id.editMapping_spinner_1);
        mKeycodeSpinners[1] = mDialogContent.findViewById(R.id.editMapping_spinner_2);
        mKeycodeSpinners[2] = mDialogContent.findViewById(R.id.editMapping_spinner_3);
        mKeycodeSpinners[3] = mDialogContent.findViewById(R.id.editMapping_spinner_4);
        mKeycodeTextviews[0] = mDialogContent.findViewById(R.id.mapping_1_textview);
        mKeycodeTextviews[1] = mDialogContent.findViewById(R.id.mapping_2_textview);
        mKeycodeTextviews[2] = mDialogContent.findViewById(R.id.mapping_3_textview);
        mKeycodeTextviews[3] = mDialogContent.findViewById(R.id.mapping_4_textview);
        mOrientationSpinner = mDialogContent.findViewById(R.id.editOrientation_spinner);
        mStrokeWidthSeekbar = mDialogContent.findViewById(R.id.editStrokeWidth_seekbar);
        mCornerRadiusSeekbar = mDialogContent.findViewById(R.id.editCornerRadius_seekbar);
        mAlphaSeekbar = mDialogContent.findViewById(R.id.editButtonOpacity_seekbar);
        mSelectBackgroundColor = mDialogContent.findViewById(R.id.editBackgroundColor_textView);
        mSelectStrokeColor = mDialogContent.findViewById(R.id.editStrokeColor_textView);
        mSelectPressedColor = mDialogContent.findViewById(R.id.editPressedColor_textView);
        mGestureModeText = mDialogContent.findViewById(R.id.editGestureMode_textView);
        mStrokePercentTextView = mDialogContent.findViewById(R.id.editStrokeWidth_textView_percent);
        mAlphaPercentTextView = mDialogContent.findViewById(R.id.editButtonOpacity_textView_percent);
        mCornerRadiusPercentTextView = mDialogContent.findViewById(R.id.editCornerRadius_textView_percent);
        mDisplayInGameCheckbox = mDialogContent.findViewById(R.id.visibility_game_checkbox);
        mDisplayInMenuCheckbox = mDialogContent.findViewById(R.id.visibility_menu_checkbox);

        //Decorative stuff
        mMappingTextView = mDialogContent.findViewById(R.id.editMapping_textView);
        mOrientationTextView = mDialogContent.findViewById(R.id.editOrientation_textView);
        mNameTextView = mDialogContent.findViewById(R.id.editName_textView);
        mCornerRadiusTextView = mDialogContent.findViewById(R.id.editCornerRadius_textView);
        mVisibilityTextView = mDialogContent.findViewById(R.id.visibility_textview);
        mSizeTextview = mDialogContent.findViewById(R.id.editSize_textView);
        mSizeXTextView = mDialogContent.findViewById(R.id.editSize_x_textView);
    }

    /**
     * A long function linking all the displayed data on the popup and,
     * the currently edited mCurrentlyEditedButton
     * @noinspection SuspiciousNameCombination
     */
    private void setupRealTimeListeners() {
        mNameEditText.addTextChangedListener((SimpleTextWatcher) s -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);

            mCurrentlyEditedButton.getProperties().name = s.toString();

            // Cheap and unoptimized, doesn't break the abstraction layer
            mCurrentlyEditedButton.setProperties(mCurrentlyEditedButton.getProperties(), false);
        });

        mWidthEditText.addTextChangedListener((SimpleTextWatcher) s -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);

            float width = safeParseFloat(s.toString());
            if (width >= 0) {
                mCurrentlyEditedButton.getProperties().setWidth(width);
                if (mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData) {
                    // Joysticks are square
                     mCurrentlyEditedButton.getProperties().setHeight(width);
                }
                mCurrentlyEditedButton.updateProperties();
            }
        });

        mHeightEditText.addTextChangedListener((SimpleTextWatcher) s -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);

            float height = safeParseFloat(s.toString());
            if (height >= 0) {
                mCurrentlyEditedButton.getProperties().setHeight(height);
                if (mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData) {
                    // Joysticks are square
                    mCurrentlyEditedButton.getProperties().setWidth(height);
                }
                mCurrentlyEditedButton.updateProperties();
            }
        });

        mSwipeableSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            mCurrentlyEditedButton.getProperties().isSwipeable = isChecked;
        });
        mToggleSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            mCurrentlyEditedButton.getProperties().isToggle = isChecked;
        });
        mPassthroughSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            mCurrentlyEditedButton.getProperties().passThruEnabled = isChecked;
        });
        mForwardLockSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            if(mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData){
                ((ControlJoystickData) mCurrentlyEditedButton.getProperties()).forwardLock = isChecked;
            }
        });
        mAbsoluteTrackingSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            if(mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData){
                ((ControlJoystickData) mCurrentlyEditedButton.getProperties()).absolute = isChecked;
            }
        });

        mAlphaSeekbar.setOnSeekBarChangeListener((SimpleSeekBarListener) (seekBar, progress, fromUser) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            mCurrentlyEditedButton.getProperties().opacity = mAlphaSeekbar.getProgress() / 100f;
            mCurrentlyEditedButton.getControlView().setAlpha(mAlphaSeekbar.getProgress() / 100f);
            setPercentageText(mAlphaPercentTextView, progress);
        });

        mStrokeWidthSeekbar.setOnSeekBarChangeListener((SimpleSeekBarListener) (seekBar, progress, fromUser) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            mCurrentlyEditedButton.getProperties().strokeWidth = mStrokeWidthSeekbar.getProgress() / 10F;
            mCurrentlyEditedButton.getProperties().legacyToAppearance();
            ControlStyleManager.syncButton(mCurrentlyEditedButton);
            setPercentageText(mStrokePercentTextView, progress);
        });

        mCornerRadiusSeekbar.setOnSeekBarChangeListener((SimpleSeekBarListener) (seekBar, progress, fromUser) -> {
            if (internalChanges) return;
            if (mCurrentlyEditedButton != null && mCurrentlyEditedButton.getControlLayoutParent() != null)
                mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
            mCurrentlyEditedButton.getProperties().cornerRadius = mCornerRadiusSeekbar.getProgress();
            mCurrentlyEditedButton.getProperties().legacyToAppearance();
            ControlStyleManager.syncButton(mCurrentlyEditedButton);
            setPercentageText(mCornerRadiusPercentTextView, progress);
        });

        for (int i = 0; i < mKeycodeSpinners.length; ++i) {
            int finalI = i;
            mKeycodeTextviews[i].setOnClickListener(v -> mKeycodeSpinners[finalI].performClick());

            mKeycodeSpinners[i].setOnItemSelectedListener((SimpleItemSelectedListener) (parent, view, position, id) -> {
                // Side note: spinner listeners are fired later than all the other ones.
                // Meaning the internalChanges bool is useless here.
                if (mCurrentlyEditedButton == null) return;
                int[] codes = mCurrentlyEditedButton.getProperties().keycodes;
                if (codes == null || finalI >= codes.length) return;
                int previousKey = codes[finalI];
                if (position < mSpecialArray.size()) {
                    codes[finalI] = mKeycodeSpinners[finalI].getSelectedItemPosition() - mSpecialArray.size();
                } else {
                    codes[finalI] = EfficientAndroidLWJGLKeycode.getValueByIndex(mKeycodeSpinners[finalI].getSelectedItemPosition() - mSpecialArray.size());
                }
                if (previousKey != codes[finalI] && mCurrentlyEditedButton.getControlLayoutParent() != null)
                    mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
                String label = (String) mKeycodeSpinners[finalI].getSelectedItem();
                mKeycodeTextviews[finalI].setText("UNKNOWN".equals(label) ? "未绑定" : label);
            });
        }

        mOrientationSpinner.setOnItemSelectedListener((SimpleItemSelectedListener) (parent, view, position, id) -> {
            // Side note, spinner listeners are fired later than all the other ones.
            // Meaning the internalChanges bool is useless here.

            if (mCurrentlyEditedButton instanceof ControlDrawer) {
                Object previousOrientation = ((ControlDrawer) mCurrentlyEditedButton).drawerData.orientation;
                ((ControlDrawer) mCurrentlyEditedButton).drawerData.orientation = ControlDrawerData.intToOrientation(mOrientationSpinner.getSelectedItemPosition());
                if (previousOrientation != ((ControlDrawer) mCurrentlyEditedButton).drawerData.orientation && mCurrentlyEditedButton.getControlLayoutParent() != null)
                    mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
                ((ControlDrawer) mCurrentlyEditedButton).syncButtons();
            }
        });

        mDisplayInGameCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges || mCurrentlyEditedButton == null) return;
            mCurrentlyEditedButton.getProperties().displayInGame = isChecked;
            if (markModified()) mCurrentlyEditedButton.getControlLayoutParent().refreshControlVisibility();
        });
        mDisplayInMenuCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges || mCurrentlyEditedButton == null) return;
            mCurrentlyEditedButton.getProperties().displayInMenu = isChecked;
            if (markModified()) mCurrentlyEditedButton.getControlLayoutParent().refreshControlVisibility();
        });
        mSelectStrokeColor.setOnClickListener(v -> {
            if (mCurrentlyEditedButton == null) return;
            mColorSelector.setAlphaEnabled(false);
            mColorSelector.setColorSelectionListener(color -> {
                if (mCurrentlyEditedButton == null) return;
                if (mCurrentlyEditedButton.getProperties().strokeColor != color) markModified();
                mCurrentlyEditedButton.getProperties().strokeColor = color;
                mCurrentlyEditedButton.getProperties().legacyToAppearance();
                ControlStyleManager.syncButton(mCurrentlyEditedButton);
            });
            appearColor(isAtRight(), mCurrentlyEditedButton.getProperties().strokeColor);
        });
        mSelectBackgroundColor.setOnClickListener(v -> {
            if (mCurrentlyEditedButton == null) return;
            mColorSelector.setAlphaEnabled(true);
            mColorSelector.setColorSelectionListener(color -> {
                if (mCurrentlyEditedButton == null) return;
                if (mCurrentlyEditedButton.getProperties().bgColor != color) markModified();
                mCurrentlyEditedButton.getProperties().bgColor = color;
                mCurrentlyEditedButton.getProperties().legacyToAppearance();
                ControlStyleManager.syncButton(mCurrentlyEditedButton);
            });
            appearColor(isAtRight(), mCurrentlyEditedButton.getProperties().bgColor);
        });
        mSelectPressedColor.setOnClickListener(v -> {
            if (mCurrentlyEditedButton == null) return;
            ControlData props = mCurrentlyEditedButton.getProperties();
            boolean dark = (mDialogContent.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            ControlData.Appearance initA = dark && props.darkAppearance != null ? props.darkAppearance : props.appearance;
            int initColor = initA != null && initA.pressed != null ? initA.pressed.fill : (initA != null && initA.normal != null ? initA.normal.fill : props.bgColor);
            mColorSelector.setAlphaEnabled(true);
            mColorSelector.setColorSelectionListener(color -> {
                if (mCurrentlyEditedButton == null) return;
                ControlData p = mCurrentlyEditedButton.getProperties();
                ControlData.Appearance a = (dark && p.darkAppearance != null) ? p.darkAppearance : p.appearance;
                if (a == null) p.appearance = a = new ControlData.Appearance();
                if (a.normal == null) { a.normal = new ControlData.PaintStyle(); a.normal.fill = p.bgColor; a.normal.outline = p.strokeColor; a.normal.strokeDp = p.strokeWidth; a.normal.text = Color.WHITE; a.normal.cornerPercent = new float[]{p.cornerRadius, p.cornerRadius, p.cornerRadius, p.cornerRadius}; }
                if (a.pressed == null) a.pressed = ControlStyleManager.copy(a.normal);
                if (a.pressed.fill == color) return;
                a.pressed.fill = color; markModified(); ControlStyleManager.syncButton(mCurrentlyEditedButton);
            });
            appearColor(isAtRight(), initColor);
        });
        mGestureModeText.setOnClickListener(v -> {
            if (mCurrentlyEditedButton == null) return;
            ControlActionExtras.show(mDialogContent.getContext(), mCurrentlyEditedButton, () -> { markModified(); ControlActionExtras.update(mGestureModeText, mCurrentlyEditedButton); });
        });
        mCornerRadiusTextView.setOnClickListener(v -> {
            if (mCurrentlyEditedButton == null) return;
            CornerRadiusDialog.show(mDialogContent.getContext(), mCurrentlyEditedButton, () -> {
                if (!markModified()) return;
                float r = mCurrentlyEditedButton.getProperties().cornerRadius;
                mCornerRadiusSeekbar.setProgress((int) r); setPercentageText(mCornerRadiusPercentTextView, (int) r);
                ControlStyleManager.syncButton(mCurrentlyEditedButton);
            });
        });
    }

    private boolean markModified() {
        if (mCurrentlyEditedButton == null || mCurrentlyEditedButton.getControlLayoutParent() == null) return false;
        mCurrentlyEditedButton.getControlLayoutParent().setModified(true);
        return true;
    }

    private float safeParseFloat(String string) {
        try { return Float.parseFloat(string); } catch (NumberFormatException e) { Log.e("EditControlPopup", e.toString()); return -1; }
    }

    public void setCurrentlyEditedButton(ControlInterface button) {
        if (mCurrentlyEditedButton != null) mCurrentlyEditedButton.getControlView().removeOnLayoutChangeListener(mLayoutChangedListener);
        mCurrentlyEditedButton = button;
        mCurrentlyEditedButton.getControlView().addOnLayoutChangeListener(mLayoutChangedListener);
    }

}
