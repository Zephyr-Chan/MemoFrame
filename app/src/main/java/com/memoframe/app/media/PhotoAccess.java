package com.memoframe.app.media;

import android.Manifest;
import android.app.Activity;
import java.util.function.Consumer;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** 集中判断照片读取范围与原始拍摄位置权限，授权结果交回页面处理。 */
public final class PhotoAccess {
    public enum Scope { NONE, SELECTED, FULL }

    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private PhotoAccess() {}

    /** 按 Android 版本组织媒体读取权限，在支持部分授权的版本上同时请求选定照片权限。 */
    public static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 34) {
            return new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        }
        if (Build.VERSION.SDK_INT >= 33) return new String[]{Manifest.permission.READ_MEDIA_IMAGES};
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    /** 先查完整读取，再判断用户是否只允许看选中的照片。都没有时返回无权访问。 */
    public static Scope scope(Context context) {
        if (granted(context, permissions()[0])) return Scope.FULL;
        if (Build.VERSION.SDK_INT >= 34 && granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) {
            return Scope.SELECTED;
        }
        return Scope.NONE;
    }

    /** 单独检查系统是否允许读原始媒体位置。照片本身没有经纬度时，即使获准也无法定位。 */
    public static boolean canReadLocation(Context context) {
        return granted(context, Manifest.permission.ACCESS_MEDIA_LOCATION);
    }

    // Android 要求先取得照片读取权，再单独申请原始照片的位置。
    /** 分别判断照片可见范围和原始位置信息读取权。系统需要弹窗时立即返回 false，授权回调再继续，避免两次请求同时弹出。 */
    public static boolean ensureLocationAccess(Activity page, int photosRequest, int locationRequest,
                                               Consumer<String> status) {
        if (scope(page) == Scope.NONE) {
            status.accept("需要先授权访问照片，才能读取拍摄地点。");
            page.requestPermissions(permissions(), photosRequest);
            return false;
        }
        if (canReadLocation(page)) return true;
        status.accept("正在请求原始照片位置权限…");
        page.requestPermissions(new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION}, locationRequest);
        return false;
    }

    /** 把系统权限检查结果转为布尔值。 */
    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
}
