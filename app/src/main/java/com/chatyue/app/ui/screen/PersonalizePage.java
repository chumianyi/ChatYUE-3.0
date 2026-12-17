package com.chatyue.app.ui.screen;

import com.chatyue.app.MainActivity;
import com.chatyue.app.core.Icons;
import com.chatyue.app.data.Prefs;
import com.chatyue.app.ui.widget.Toggle;

/** 个性化：默认保持原版，用户可主动切到修正后的按钮配色。 */
public class PersonalizePage extends BasePage {

    public PersonalizePage(MainActivity a) {
        super(a, "个性化", "按钮与开关配色");
        build();
    }

    private void build() {
        resetContent();
        heading("按钮配色",
                "默认是原版，不做任何改动。想换成修正后的颜色时再打开下面的开关。");

        section("功能开关");
        toggleRow(Icons.BRUSH, "正常配色",
                "关闭＝原版（反馈前的样子）；开启＝按下时只轻微压暗，颜色和方向一致",
                Prefs.buttonNormalColors(act), new Toggle.Listener() {
                    public void onToggle(boolean checked) {
                        Prefs.setButtonNormalColors(act, checked);
                        act.toast(checked ? "已切换到正常按钮配色" : "已恢复原版按钮配色");
                        build();
                    }
                });
        note("只影响自绘开关按下时的颜色，不改变布局、字号和主题。改动立即生效。");

        section("启动与公告");
        toggleRow(Icons.INFO, "关闭更新日志",
                "开启后启动时不再弹出更新公告；版本说明仍可在「关于 → 更新日志」查看",
                Prefs.hideAnnouncement(act), new Toggle.Listener() {
                    public void onToggle(boolean checked) {
                        Prefs.setHideAnnouncement(act, checked);
                        act.toast(checked ? "已关闭启动公告" : "已恢复启动公告");
                        build();
                    }
                });
        note("这个开关只拦启动弹窗，不影响「关于」里的更新日志页面。");
    }

    @Override
    public void onPageShown() {
        build();
    }
}
