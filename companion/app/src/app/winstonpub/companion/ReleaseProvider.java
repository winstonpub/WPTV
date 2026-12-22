
package app.winstonpub.companion;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
public final class ReleaseProvider extends ContentProvider {
    public boolean onCreate(){return true;}
    private File file(Uri u) {
        if(u.getPath()==null || !u.getPath().equals("/update.apk")) throw new SecurityException("Invalid path");
        return new File(new File(getContext().getCacheDir(),"release"),"update.apk");
    }
    public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        if(!"r".equals(mode)) throw new SecurityException("Read only");
        return ParcelFileDescriptor.open(file(u),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public String getType(Uri u){return "application/vnd.android.package-archive";}
    public Cursor query(Uri u,String[] p,String s,String[] args,String sort) {
        if(p==null) p=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(p); Object[] row=new Object[p.length];
        for(int i=0;i<p.length;i++) {
            if(OpenableColumns.DISPLAY_NAME.equals(p[i])) row[i]="update.apk";
            if(OpenableColumns.SIZE.equals(p[i])) row[i]=file(u).length();
        }
        c.addRow(row); return c;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
