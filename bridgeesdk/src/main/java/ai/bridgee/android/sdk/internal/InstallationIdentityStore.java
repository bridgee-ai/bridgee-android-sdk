package ai.bridgee.android.sdk.internal;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/** Identidade local, sem backup automático; commit antes de rede/analytics. */
public final class InstallationIdentityStore {
    private static final Object PROCESS_LOCK=new Object();
    private final File database;
    public InstallationIdentityStore(Context context) {
        this(new File(context.getApplicationContext().getNoBackupFilesDir(),"bridgee-installations.db"));
    }
    InstallationIdentityStore(File database) { this.database=database; }
    public String getOrCreate(String tenantId) { return access(tenantId,false).id; }
    public boolean claimDelivery(String tenantId) { return access(tenantId,true).claimed; }
    private static final class Identity {
        final String id;final boolean claimed;
        Identity(String id,boolean claimed) {this.id=id;this.claimed=claimed;}
    }
    private Identity access(String tenantId,boolean claim) {
        synchronized(PROCESS_LOCK) {
            // Serializa também a criação do arquivo entre processos do app.
            try(java.io.RandomAccessFile file=new java.io.RandomAccessFile(database.getPath()+".lock","rw");
                    java.nio.channels.FileChannel channel=file.getChannel();
                    java.nio.channels.FileLock lock=channel.tryLock()) {
                if(lock==null)throw new IllegalStateException();
                if(database.exists()&&database.length()==0)throw new IllegalStateException();
                return accessLocked(tenantId,claim);
            } catch(Exception error) {throw new IllegalStateException("installation_store_unavailable");}
        }
    }
    private Identity accessLocked(String tenantId,boolean claim) {
        try {
            if(tenantId==null||tenantId.trim().isEmpty())throw new IllegalArgumentException();
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(tenantId.getBytes(StandardCharsets.UTF_8));
            StringBuilder scope=new StringBuilder();for(byte value:digest)scope.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
            // O handler padrão pode apagar um banco corrompido e gerar outro ID.
            // O registro financeiro nunca faz essa recuperação destrutiva.
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(database.getAbsolutePath(),null,SQLiteDatabase.CREATE_IF_NECESSARY,
                    corrupt->{throw new IllegalStateException("installation_store_corrupt");})) {
                db.execSQL("PRAGMA synchronous=FULL");
                db.execSQL("CREATE TABLE IF NOT EXISTS installations(scope TEXT PRIMARY KEY,installation_id TEXT NOT NULL UNIQUE,delivery_claimed INTEGER NOT NULL DEFAULT 0 CHECK(delivery_claimed IN (0,1)))");
                Identity result;
                db.beginTransaction();
                try {
                    db.execSQL("INSERT OR IGNORE INTO installations(scope,installation_id) VALUES(?,?)",new Object[]{scope.toString(),UUID.randomUUID().toString()});
                    try(Cursor row=db.rawQuery("SELECT installation_id,delivery_claimed FROM installations WHERE scope=?",new String[]{scope.toString()})) {
                        if(!row.moveToFirst())throw new IllegalStateException();
                        String id=row.getString(0);
                        if(!id.matches("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}"))throw new IllegalStateException();
                        boolean claimed=claim&&row.getInt(1)==0;
                        if(claimed)db.execSQL("UPDATE installations SET delivery_claimed=1 WHERE scope=?",new Object[]{scope.toString()});
                        result=new Identity(id,claimed);
                    }
                    db.setTransactionSuccessful();
                } finally {db.endTransaction();}
                return result;
            }
        } catch(Exception error) {
            // Não regenerar o ID após corrupção/falha: isso poderia debitar outra instalação.
            throw new IllegalStateException("installation_store_unavailable");
        }
    }
}
