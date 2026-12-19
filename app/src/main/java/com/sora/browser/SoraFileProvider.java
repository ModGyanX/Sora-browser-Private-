package com.sora.browser;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;

/** FileProvider equivalent (project me AndroidX nahi hai): app files ko
 *  content:// uri se safely share/open karta hai, FileUriExposedException nahi. */
public class SoraFileProvider extends ContentProvider {
    public static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority("com.sora.browser.files")
                .appendPath(f.getAbsolutePath()).build();
    }
    private File fileFor(Uri uri) {
        String path = uri.getPath();
        return path != null ? new File(path) : null;
    }
    @Override public boolean onCreate() { return true; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = fileFor(uri);
        if (f == null || !f.exists()) throw new FileNotFoundException();
        // Sirf app ke apne folders / public Downloads-Movies Sora allow
        String p = f.getAbsolutePath();
        String pkg = getContext() != null ? getContext().getPackageName() : "com.sora.browser";
        if (!p.contains(pkg) && !p.contains("/Sora/") && !p.contains("/Sora")) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri) {
        File f = fileFor(uri);
        if (f == null) return "application/octet-stream";
        String ext = MimeTypeMap.getFileExtensionFromUrl(f.getName());
        String m = ext != null ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase()) : null;
        return m != null ? m : "application/octet-stream";
    }
    @Override public Cursor query(Uri uri, String[] proj, String sel, String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        File f = fileFor(uri);
        if (f != null) c.addRow(new Object[]{f.getName(), f.length()});
        return c;
    }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
