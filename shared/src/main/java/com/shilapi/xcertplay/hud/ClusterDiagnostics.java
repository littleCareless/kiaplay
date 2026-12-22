// SPDX-License-Identifier: GPL-3.0-only
package com.shilapi.xcertplay.hud;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

/** Read-only. Never initiates a vehicle connection or reports journey data. */
public final class ClusterDiagnostics extends Activity {
    private TextView view;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        view = new TextView(this);
        int pad = (int)(24 * getResources().getDisplayMetrics().density);
        view.setPadding(pad, pad, pad, pad);
        view.setTextSize(19);
        view.setLineSpacing(8, 1.2f);
        scroll.addView(view);
        setContentView(scroll);
        view.setOnClickListener(v -> refresh());
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    private void refresh() {
        view.setText("仪表导航诊断  /  T3113C\n\n" + ClusterAccess.report(this)
            + "\n\n点击文字刷新。此页只读，不发送测试指令。\n接口正常返回不能证明仪表已显示。请驻车核对。");
    }
}
