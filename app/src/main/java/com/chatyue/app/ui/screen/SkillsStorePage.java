package com.chatyue.app.ui.screen;

import android.view.View;
import android.widget.BaseAdapter;
import android.widget.ListView;

import com.chatyue.app.MainActivity;
import com.chatyue.app.core.Icons;
import com.chatyue.app.core.Palette;
import com.chatyue.app.core.Ui;
import com.chatyue.app.data.Skills;
import com.chatyue.app.ui.widget.MenuRow;
import com.chatyue.app.ui.widget.TopBar;

import java.util.ArrayList;

/**
 * 5.0 远程技能商店：从 http://137.175.107.153:24513/skills 拉取远程技能，
 * 与内置技能合并展示，用户可以一键开关。
 *
 * 注意：BasePage 的 ScrollView 骨架在 super() 后 removeView 掉，
 * 换成全屏 ListView（自己滚）。ListView 嵌 ScrollView 会导致只显示第一项高度。
 */
public class SkillsStorePage extends BasePage {

    private ListView list;
    private Adapter adapter;
    private ArrayList<Skills.Skill> items = new ArrayList<Skills.Skill>();

    public SkillsStorePage(MainActivity a) {
        // super 会加 scroll + content，构造完立即拿掉，换成全屏 ListView
        super(a, "技能商店", "http://137.175.107.153:24513/skills");
        removeView(scroll);

        list = new ListView(act);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        list.setCacheColorHint(0);
        list.setVerticalScrollBarEnabled(false);
        list.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), Ui.dp(24));
        list.setClipToPadding(false);
        list.setBackgroundColor(0);
        adapter = new Adapter();
        list.setAdapter(adapter);

        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.FILL_PARENT,
                android.widget.FrameLayout.LayoutParams.FILL_PARENT);
        lp.topMargin = Ui.dp(66);
        addView(list, lp);

        load();
    }

    private void load() {
        items.clear();
        Skills.Skill[] builtin = Skills.builtin();
        for (int i = 0; i < builtin.length; i++) items.add(builtin[i]);
        final ArrayList<Skills.Skill> remote = Skills.remote(act);
        for (int i = 0; i < remote.size(); i++) items.add(remote.get(i));
        adapter.notifyDataSetChanged();
        // 后台刷新远程列表
        Skills.fetchRemote(act, new Skills.RemoteCallback() {
            public void onResult(ArrayList<Skills.Skill> skills, boolean fromNetwork, String error) {
                items.clear();
                Skills.Skill[] b = Skills.builtin();
                for (int i = 0; i < b.length; i++) items.add(b[i]);
                for (int i = 0; i < skills.size(); i++) items.add(skills.get(i));
                adapter.notifyDataSetChanged();
                if (!fromNetwork && error != null) act.toast("远程技能拉取失败：" + error);
                else if (fromNetwork) act.toast("已刷新技能商店");
            }
        });
    }

    private class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }
        public Object getItem(int pos) { return items.get(pos); }
        public long getItemId(int pos) { return pos; }

        public View getView(int pos, View cv, android.view.ViewGroup parent) {
            Skills.Skill s = items.get(pos);
            MenuRow row = cv instanceof MenuRow ? (MenuRow) cv
                    : new MenuRow(act, MenuRow.STYLE_CARD);
            row.position(pos == 0, pos == items.size() - 1);
            row.divider(pos < items.size() - 1);
            row.icon(s.icon, Palette.PINK_SOFT, Palette.PINK_DEEP);
            row.title((s.remote ? "远程 · " : "") + s.name);
            String desc = s.desc == null ? "" : s.desc;
            if (desc.length() > 52) desc = desc.substring(0, 52) + "…";
            row.desc(desc);
            row.chevron(false);
            final android.widget.CheckBox box = new android.widget.CheckBox(act);
            box.setChecked(Skills.enabled(act, s.id));
            box.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(android.widget.CompoundButton v, boolean checked) {
                    Skills.setEnabled(act, s.id, checked);
                    act.toast(checked ? "已启用：" + s.name : "已关闭：" + s.name);
                }
            });
            row.trailing(box);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    box.setChecked(!box.isChecked());
                }
            });
            return row;
        }
    }
}
