package ai.bridgee.internal.runtime;
import android.app.Activity;
import android.os.Bundle;
import ai.bridgee.android.sdk.*;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
public final class RuntimeActivity extends Activity {
 private final List<String> checks=new ArrayList<>();private String stage="setup";
 private static final class Provider implements AnalyticsProvider {
  final Map<String,Bundle> events=new LinkedHashMap<>(); final Map<String,String> properties=new LinkedHashMap<>();int eventCount=0;
  public synchronized void logEvent(String name,Bundle values){events.put(name,new Bundle(values));eventCount++;}
  public synchronized void setUserProperty(String name,String value){properties.put(name,value);}
 }
 @Override public void onCreate(Bundle saved){super.onCreate(saved);new Thread(this::evaluate,"BridgeeFixture").start();}
 private void check(String name,boolean condition){stage=name;if(!condition)throw new IllegalStateException("fixture_contract_failed");checks.add(name);}
 private MatchResponse call(BridgeeSDK sdk,boolean consent,boolean preserve) throws Exception {
  CountDownLatch latch=new CountDownLatch(1);MatchResponse[] value={null};Exception[] failure={null};
  sdk.firstOpenWithConsent(new MatchBundle(),consent,preserve,new ResponseCallback<MatchResponse>(){
   public void ok(MatchResponse result){value[0]=result;latch.countDown();}
   public void error(Exception error){failure[0]=error;latch.countDown();}
  });
  if(!latch.await(10,TimeUnit.SECONDS))throw new IllegalStateException("fixture_callback_timeout");
  if(failure[0]!=null)throw failure[0];return value[0];
 }
 private void evaluate(){
  JSONObject result=new JSONObject();boolean replay=getIntent().getBooleanExtra("replay",false);
  try {
   File database=new File(getNoBackupFilesDir(),"bridgee-installations.db"),identityFile=new File(getFilesDir(),"fixture-id.txt");
   boolean existed=database.exists();String expected=replay?new String(java.nio.file.Files.readAllBytes(identityFile.toPath()),StandardCharsets.UTF_8):null;
   check("initial_store_state",existed==replay);
   Provider provider=new Provider();SyntheticTransport transport=new SyntheticTransport(expected);URL.setURLStreamHandlerFactory(transport);
   BridgeeSDK dry=BridgeeSDK.create(this,provider,"synthetic-runtime","synthetic-not-a-credential",true);
   check("dry_run_no_io","dry_run".equals(call(dry,true,false).getMatchState()) && database.exists()==existed && transport.count==0);
   boolean denied=false;try{call(dry,false,false);}catch(IllegalStateException error){denied="attribution_consent_required".equals(error.getMessage());}
   check("consent_denied_no_io",denied && transport.count==0 && database.exists()==existed);
   check("native_google_no_io","native_google_preserved".equals(call(dry,true,true).getMatchState()) && transport.count==0 && database.exists()==existed);
   stage="live_sdk_setup";BridgeeSDK sdk=BridgeeSDK.create(this,provider,"synthetic-runtime","synthetic-not-a-credential",false);
   stage="unmatched_query";check("unmatched_no_analytics","unmatched".equals(call(sdk,true,false).getMatchState()) && provider.eventCount==0 && provider.properties.isEmpty());
   stage="positive_query";MatchResponse positive=call(sdk,true,false);
   check("positive_utms","resolved".equals(positive.getMatchState()) && "fixture-source".equals(positive.getUtmSource()) && "fixture-medium".equals(positive.getUtmMedium()) && "fixture-campaign".equals(positive.getUtmCampaign()));
   check("campaign_event_count",provider.eventCount==(replay?0:2) && (replay||provider.events.keySet().equals(new HashSet<>(Arrays.asList("campaign_details","synthetic_runtime_campaign_details")))));
   boolean params=true;for(Bundle values:provider.events.values())params=params && "fixture-source".equals(values.getString("utm_source")) && "fixture-medium".equals(values.getString("utm_medium")) && "fixture-campaign".equals(values.getString("utm_campaign"));
   check("campaign_event_parameters",params);
   check("campaign_properties",replay?provider.properties.isEmpty():provider.properties.size()==3 && "fixture-source".equals(provider.properties.get("install_source")) && "fixture-medium".equals(provider.properties.get("install_medium")) && "fixture-campaign".equals(provider.properties.get("install_campaign")));
   call(sdk,true,false);check("repeated_delivery_deduplicated",provider.eventCount==(replay?0:2));
   Provider replacement=new Provider();call(BridgeeSDK.create(this,replacement,"synthetic-runtime","synthetic-not-a-credential",false),true,false);
   check("sdk_recreation_preserves_claim",replacement.eventCount==0 && replacement.properties.isEmpty());
   check("request_scope_and_stable_uuid",transport.count==4 && transport.valid && transport.identity!=null);
   check("identity_persisted",database.isFile() && database.length()>0);
   try(FileOutputStream stream=new FileOutputStream(identityFile)){stream.write(transport.identity.getBytes(StandardCharsets.UTF_8));}
   result.put("status","passed").put("checks",new JSONArray(checks)).put("replay",replay).put("mode","synthetic-http-native-android").put("requestCount",transport.count).put("realTenant",false).put("productionModified",false);
  }catch(Exception error){try{result.put("status","failed").put("failedStage",stage).put("errorType",error.getClass().getSimpleName()).put("checks",new JSONArray(checks));String message=error.getMessage();if(Arrays.asList("without internet connection","fixture_callback_timeout","fixture_request_rejected","installation_store_unavailable","fixture_contract_failed").contains(message))result.put("errorCode",message);}catch(JSONException ignored){}}
  android.util.AtomicFile destination=new android.util.AtomicFile(new File(getFilesDir(),"runtime.json"));FileOutputStream stream=null;try{stream=destination.startWrite();stream.write(result.toString().getBytes(StandardCharsets.UTF_8));destination.finishWrite(stream);}catch(IOException error){if(stream!=null)destination.failWrite(stream);}
 }
}
