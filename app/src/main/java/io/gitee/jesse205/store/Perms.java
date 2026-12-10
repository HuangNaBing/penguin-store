package io.gitee.jesse205.store;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 权限名的中文标签与敏感度。
 *
 * 只认短名（最后一段）：豌豆荚这类包会同时声明 android.permission.READ_SETTINGS
 * 和七八个厂商自己的 com.xxx.launcher.permission.READ_SETTINGS，段名一样，含义一样。
 */
final class Perms {

    /** 短名 → 中文。两两一组，顺序即登记顺序。 */
    private static final String[] PAIRS = {
            "INTERNET", "访问网络",
            "ACCESS_NETWORK_STATE", "查看网络状态",
            "CHANGE_NETWORK_STATE", "修改网络状态",
            "ACCESS_WIFI_STATE", "查看 Wi-Fi 状态",
            "CHANGE_WIFI_STATE", "修改 Wi-Fi 状态",
            "CHANGE_WIFI_MULTICAST_STATE", "收发局域网组播",
            "NFC", "使用 NFC",
            "BLUETOOTH", "使用蓝牙",
            "BLUETOOTH_ADMIN", "管理蓝牙",
            "READ_EXTERNAL_STORAGE", "读取存储",
            "WRITE_EXTERNAL_STORAGE", "写入存储",
            "MANAGE_EXTERNAL_STORAGE", "管理所有文件",
            "MOUNT_UNMOUNT_FILESYSTEMS", "挂载文件系统",
            "READ_MEDIA_IMAGES", "读取照片",
            "READ_MEDIA_VIDEO", "读取视频",
            "READ_MEDIA_AUDIO", "读取音乐",
            "ACCESS_MEDIA_LOCATION", "读取照片位置",
            "CAMERA", "使用相机",
            "FLASHLIGHT", "使用闪光灯",
            "RECORD_AUDIO", "录制音频",
            "MODIFY_AUDIO_SETTINGS", "修改音频设置",
            "ACCESS_FINE_LOCATION", "精确位置",
            "ACCESS_COARSE_LOCATION", "大致位置",
            "ACCESS_BACKGROUND_LOCATION", "后台定位",
            "READ_CONTACTS", "读取通讯录",
            "WRITE_CONTACTS", "修改通讯录",
            "GET_ACCOUNTS", "读取账户",
            "MANAGE_ACCOUNTS", "管理账户",
            "AUTHENTICATE_ACCOUNTS", "使用账户登录",
            "USE_CREDENTIALS", "使用账户凭据",
            "READ_CALL_LOG", "读取通话记录",
            "WRITE_CALL_LOG", "写入通话记录",
            "CALL_PHONE", "拨打电话",
            "READ_PHONE_STATE", "读取电话状态",
            "READ_PHONE_NUMBERS", "读取本机号码",
            "READ_SMS", "读取短信",
            "SEND_SMS", "发送短信",
            "RECEIVE_SMS", "接收短信",
            "READ_CALENDAR", "读取日历",
            "WRITE_CALENDAR", "写入日历",
            "BODY_SENSORS", "读取身体传感器",
            "ACTIVITY_RECOGNITION", "识别运动状态",
            "POST_NOTIFICATIONS", "发送通知",
            "SYSTEM_ALERT_WINDOW", "显示悬浮窗",
            "SYSTEM_OVERLAY_WINDOW", "显示系统浮层",
            "DISABLE_KEYGUARD", "解除锁屏",
            "WAKE_LOCK", "阻止休眠",
            "VIBRATE", "振动",
            "FOREGROUND_SERVICE", "运行前台服务",
            "REQUEST_INSTALL_PACKAGES", "安装应用",
            "QUERY_ALL_PACKAGES", "读取已装应用列表",
            "RECEIVE_BOOT_COMPLETED", "开机自启",
            "KILL_BACKGROUND_PROCESSES", "结束后台进程",
            "GET_TASKS", "读取运行中任务",
            "GET_PACKAGE_SIZE", "读取应用占用",
            "CLEAR_APP_CACHE", "清理应用缓存",
            "WRITE_SETTINGS", "修改系统设置",
            "READ_SETTINGS", "读取系统设置",
            "SET_WALLPAPER", "设置壁纸",
            "SET_WALLPAPER_HINTS", "调整壁纸尺寸",
            "INSTALL_SHORTCUT", "创建桌面快捷方式",
            "UNINSTALL_SHORTCUT", "删除桌面快捷方式",
            "EXPAND_STATUS_BAR", "展开状态栏",
            "REORDER_TASKS", "调整任务顺序",
            "BIND_ACCESSIBILITY_SERVICE", "接入无障碍服务",
            "BROADCAST_PACKAGE_ADDED", "监听应用安装",
            "BROADCAST_PACKAGE_CHANGED", "监听应用变化",
            "BROADCAST_PACKAGE_REPLACED", "监听应用更新",
            "BROADCAST_PACKAGE_INSTALL", "监听安装广播",
            "RESTART_PACKAGES", "重启应用",
            "PACKAGE_USAGE_STATS", "读取使用统计",
            "WRITE_SYNC_SETTINGS", "修改同步设置",
            "USE_BIOMETRIC", "使用生物识别",
            "USE_FINGERPRINT", "使用指纹",
    };

    /** 会弹窗问用户、或直接接触到隐私数据的那些。 */
    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
            "CAMERA", "RECORD_AUDIO",
            "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
            "READ_CONTACTS", "WRITE_CONTACTS",
            "READ_SMS", "SEND_SMS", "RECEIVE_SMS",
            "READ_CALL_LOG", "WRITE_CALL_LOG", "CALL_PHONE",
            "READ_PHONE_STATE", "READ_PHONE_NUMBERS",
            "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE",
            "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
            "ACCESS_MEDIA_LOCATION",
            "READ_CALENDAR", "WRITE_CALENDAR",
            "BODY_SENSORS", "GET_ACCOUNTS"
    ));

    private static final Map<String, String> LABEL = new HashMap<>();

    static {
        for (int i = 0; i < PAIRS.length; i += 2) LABEL.put(PAIRS[i], PAIRS[i + 1]);
    }

    private Perms() {
    }

    static String shortName(String full) {
        if (full == null) return "";
        int dot = full.lastIndexOf('.');
        return dot < 0 || dot == full.length() - 1 ? full : full.substring(dot + 1);
    }

    /** 中文标签；不认识的给短名。 */
    static String label(String full) {
        String s = LABEL.get(shortName(full));
        return s == null ? shortName(full) : s;
    }

    static boolean known(String full) {
        return LABEL.containsKey(shortName(full));
    }

    static boolean sensitive(String full) {
        return DANGEROUS.contains(shortName(full));
    }

    /** 排序权重：敏感的在前，其次是认识的，最后是厂商自定义。 */
    static int rank(String full) {
        if (sensitive(full)) return 0;
        if (known(full)) return 1;
        return 2;
    }
}