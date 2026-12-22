// SPDX-License-Identifier: GPL-3.0-only
package com.shilapi.xcertplay.hud;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Process-wide Android Automotive client. Only call connect/write on the output worker. */
public final class ClusterAccess {
    static final String PERMISSION = "android.car.permission.CAR_VENDOR_EXTENSION";
    private static volatile Context app;
    private static volatile Object car;
    private static volatile Endpoint endpoint;
    private static volatile String state = "等待导航";
    private static volatile String lastFailure = "无";
    private static volatile long accepted;
    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            state = "服务已连接";
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            endpoint = null;
            state = "服务断开";
        }
    };
    private ClusterAccess() {}

    public static synchronized void init(Context context) {
        if (app != null) return;
        app = context.getApplicationContext();
        if (!permitted(app)) state = "未获厂商属性权限";
        new Thread(() -> {
            if (android.os.Build.VERSION.SDK_INT >= 25) {
                try { Shortcut.install(app); } catch (RuntimeException | LinkageError ignored) {
                    // Some head-unit launchers do not implement shortcuts.
                }
            }
            if (available()) warmUp();
        }, "cluster-connect").start();
    }

    private static final class Shortcut {
        @android.annotation.TargetApi(25)
        static void install(Context context) {
            android.content.pm.ShortcutManager shortcuts =
                    context.getSystemService(android.content.pm.ShortcutManager.class);
            if (shortcuts == null) return;
            for (android.content.pm.ShortcutInfo info : shortcuts.getDynamicShortcuts())
                if ("cluster_status".equals(info.getId())) return;
            shortcuts.addDynamicShortcuts(java.util.Collections.singletonList(
                    new android.content.pm.ShortcutInfo.Builder(context, "cluster_status")
                        .setShortLabel("仪表导航诊断")
                        .setIntent(new android.content.Intent(context, ClusterDiagnostics.class)
                                .setAction(android.content.Intent.ACTION_VIEW))
                        .build()));
        }
    }

    private static synchronized void warmUp() {
        try {
            if (endpoint == null) state = connect() == null ? "等待服务连接" : "接口就绪";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            state = "服务初始化失败 " + e.getClass().getSimpleName();
        }
    }

    static boolean permitted(Context c) {
        return c != null && c.checkPermission(PERMISSION, android.os.Process.myPid(),
                android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean available() {
        return permitted(app);
    }

    public static String report(Context context) {
        Endpoint e = endpoint;
        return "厂商属性权限  " + (permitted(context) ? "已授予" : "未授予")
                + "\n输出接口  " + (e == null ? "未连接" : e.service)
                + "\n当前状态  " + state + "\n接口正常返回  " + accepted + " 次"
                + "\n最近失败  " + lastFailure;
    }

    static final class Endpoint {
        final String service;
        final Object manager;
        final Method setter;
        Endpoint(String name, Object target) throws NoSuchMethodException {
            service = name;
            manager = target;
            setter = name.equals("property")
                    ? target.getClass().getMethod("setProperty", Class.class, int.class, int.class, Object.class)
                    : target.getClass().getMethod("setGlobalProperty", Class.class, int.class, Object.class);
        }
        boolean send(int id, Object value) throws ReflectiveOperationException {
            Object result = service.equals("property")
                    ? setter.invoke(manager, value.getClass(), id, 0, value)
                    : setter.invoke(manager, value.getClass(), id, value);
            return !Boolean.FALSE.equals(result);
        }
    }

    // Both APIs share the system permission boundary. Never retry a rejected write via another API.
    static Endpoint select(Object client) throws ReflectiveOperationException {
        Method get = client.getClass().getMethod("getCarManager", String.class);
        Object primary = get.invoke(client, "property");
        if (primary != null) {
            try { return new Endpoint("property", primary); }
            catch (NoSuchMethodException missing) { /* older SDK */ }
        }
        Object vendor = get.invoke(client, "vendor_extension");
        return vendor == null ? null : new Endpoint("vendor_extension", vendor);
    }

    private static Endpoint connect() throws ReflectiveOperationException {
        if (endpoint != null) return endpoint;
        Class<?> api = Class.forName("android.car.Car");
        if (car == null) {
            try {
                car = api.getMethod("createCar", Context.class).invoke(null, app);
            } catch (NoSuchMethodException legacy) {
                Object client = api.getMethod("createCar", Context.class, ServiceConnection.class)
                        .invoke(null, app, CONNECTION);
                if (client == null) return null;
                api.getMethod("connect").invoke(client);
                car = client;
            }
        }
        if (car == null || !Boolean.TRUE.equals(api.getMethod("isConnected").invoke(car))) return null;
        endpoint = select(car);
        return endpoint;
    }

    public static synchronized boolean write(int id, Object value) {
        if (!available()) return failed(id, "未获厂商属性权限");
        try {
            Endpoint e = connect();
            if (e == null) return failed(id, "服务未就绪或接口缺失");
            if (!e.send(id, value)) return failed(id, "属性拒绝");
            accepted++;
            state = "接口已返回";
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Throwable cause = error instanceof InvocationTargetException ? error.getCause() : error;
            if (cause instanceof SecurityException) return failed(id, "系统拒绝授权");
            if (cause instanceof IllegalArgumentException) return failed(id, "属性或类型不支持");
            endpoint = null;
            return failed(id, cause == null ? "调用失败" : cause.getClass().getSimpleName());
        }
    }

    private static boolean failed(int id, String reason) {
        state = reason;
        lastFailure = reason + " (" + id + ")";
        return false;
    }
}
