package com.yg.campusrun;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 零依赖轻量 FileProvider：仅向系统包安装器暴露应用私有更新目录下的 APK 文件。
 */
public class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.yg.campusrun.apkprovider";

    public static File getUpdateApkFile(Context ctx) {
        File dir = ctx.getExternalFilesDir("updates");
        if (dir == null) dir = new File(ctx.getFilesDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "CampusRun-update.apk");
    }

    public static Uri getUpdateApkUri(Context ctx) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("CampusRun-update.apk")
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("no context");
        File f = getUpdateApkFile(ctx);
        if (!f.exists()) throw new FileNotFoundException("apk not found");
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        Context ctx = getContext();
        File f = ctx != null ? getUpdateApkFile(ctx) : null;
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor mc = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = "CampusRun-update.apk";
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = (f != null && f.exists()) ? Long.valueOf(f.length()) : Long.valueOf(0L);
            }
        }
        mc.addRow(row);
        return mc;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
