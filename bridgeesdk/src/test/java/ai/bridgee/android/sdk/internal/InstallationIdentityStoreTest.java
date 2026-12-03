package ai.bridgee.android.sdk.internal;

import android.content.Context;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
public class InstallationIdentityStoreTest {
    @Test public void survivesClosedDatabaseAndStoreRecreationButIsScopedByTenant() {
        Context context=RuntimeEnvironment.getApplication();
        String id=new InstallationIdentityStore(context).getOrCreate("tenant-a");
        assertEquals(id,new InstallationIdentityStore(context).getOrCreate("tenant-a"));
        assertNotEquals(id,new InstallationIdentityStore(context).getOrCreate("tenant-b"));
        assertEquals(4,UUID.fromString(id).version());
        assertTrue(new File(context.getNoBackupFilesDir(),"bridgee-installations.db").isFile());
        assertFalse(new File(context.getFilesDir(),"bridgee-installations.db").exists());
    }
    @Test public void concurrentInstancesReturnOneCommittedIdentityAndOneDeliveryClaim() throws Exception {
        Context context=RuntimeEnvironment.getApplication();ExecutorService pool=Executors.newFixedThreadPool(3);
        try {
            List<Callable<String>> ids=new ArrayList<>();for(int i=0;i<3;i++)ids.add(()->new InstallationIdentityStore(context).getOrCreate("concurrent"));
            Set<String> unique=new HashSet<>();for(Future<String> id:pool.invokeAll(ids))unique.add(id.get());assertEquals(1,unique.size());
            List<Callable<Boolean>> claims=new ArrayList<>();for(int i=0;i<3;i++)claims.add(()->new InstallationIdentityStore(context).claimDelivery("concurrent"));
            int count=0;for(Future<Boolean> claim:pool.invokeAll(claims))if(claim.get())count++;assertEquals(1,count);
            assertEquals(unique.iterator().next(),new InstallationIdentityStore(context).getOrCreate("concurrent"));
        } finally {pool.shutdownNow();}
    }
    @Test public void corruptionFailsClosedWithoutReplacingInstallationIdentity() throws Exception {
        File file=new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(),"corrupt.db");
        Files.write(file.toPath(),"synthetic-corrupted-database".getBytes(StandardCharsets.UTF_8));
        try {new InstallationIdentityStore(file).getOrCreate("tenant-a");fail("Corruption must not generate another installation");}
        catch(IllegalStateException error){assertEquals("installation_store_unavailable",error.getMessage());assertNull(error.getCause());}
        assertEquals("synthetic-corrupted-database",new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void deliveryClaimDoesNotPreventResolvingWithSameIdentityAfterRestart() {
        Context context=RuntimeEnvironment.getApplication();String id=new InstallationIdentityStore(context).getOrCreate("retry");
        assertTrue(new InstallationIdentityStore(context).claimDelivery("retry"));
        assertFalse(new InstallationIdentityStore(context).claimDelivery("retry"));
        assertEquals(id,new InstallationIdentityStore(context).getOrCreate("retry"));
    }
    @Test public void truncatedExistingDatabaseDoesNotGenerateAnotherIdentity() throws Exception {
        File file=new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(),"truncated.db");
        assertTrue(file.createNewFile());
        try {new InstallationIdentityStore(file).getOrCreate("tenant-a");fail("Truncated database cannot become a new installation");}
        catch(IllegalStateException error){assertEquals("installation_store_unavailable",error.getMessage());}
        assertEquals(0,file.length());
    }
    @Test public void busyLockFailsInsteadOfWaitingOrCreatingAnotherIdentity() throws Exception {
        File database=new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(),"busy.db");
        try(java.io.RandomAccessFile file=new java.io.RandomAccessFile(database.getPath()+".lock","rw");
                java.nio.channels.FileChannel channel=file.getChannel();java.nio.channels.FileLock lock=channel.lock()) {
            try {new InstallationIdentityStore(database).getOrCreate("tenant-a");fail("Busy lock must fail closed");}
            catch(IllegalStateException error){assertEquals("installation_store_unavailable",error.getMessage());}
            assertFalse(database.exists());
        }
    }
}
