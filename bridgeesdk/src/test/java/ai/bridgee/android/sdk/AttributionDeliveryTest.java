package ai.bridgee.android.sdk;

import android.os.Bundle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public class AttributionDeliveryTest {
    @Test
    public void campaignAndProviderErrorsNeverEnterSdkLogs() {
        org.robolectric.shadows.ShadowLog.clear();
        AnalyticsProvider provider = new AnalyticsProvider() {
            public void setUserProperty(String name, String value) {
                throw new IllegalStateException("private-provider-error");
            }
            public void logEvent(String name, Bundle params) {
                throw new IllegalStateException("private-provider-error");
            }
        };
        BridgeeSDK sdk = new BridgeeSDK(RuntimeEnvironment.getApplication(), provider,
            "private-tenant", "private-key", false);
        sdk.deliverAttribution(new MatchResponse("private-source", "private-medium", "private-campaign"));
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogs()) {
            assertFalse(item.msg.contains("private-"));
            assertNull(item.throwable);
        }
    }
    static class RecordingProvider implements AnalyticsProvider {
        final List<String> events = new ArrayList<>();
        final Map<String, String> properties = new HashMap<>();
        Bundle lastParams;

        public void setUserProperty(String name, String value) { properties.put(name, value); }
        public void logEvent(String name, Bundle params) {
            events.add(name);
            lastParams = params;
        }
    }

    @Test
    public void keepsCampaignAndPropertiesWithoutEmittingFirstOpenOrPurchase() {
        RecordingProvider provider = new RecordingProvider();
        BridgeeSDK sdk = new BridgeeSDK(RuntimeEnvironment.getApplication(), provider,
            "tenant-test", "test-only", false);
        sdk.deliverAttribution(new MatchResponse("TikTok", "paid_social", "Launch+Summer"));
        assertEquals(java.util.Arrays.asList("tenant_test_campaign_details", "campaign_details"), provider.events);
        assertEquals("TikTok", provider.properties.get("install_source"));
        assertEquals("paid_social", provider.properties.get("install_medium"));
        assertEquals("Launch+Summer", provider.properties.get("install_campaign"));
        assertEquals("Launch+Summer", provider.lastParams.getString("campaign"));
    }

    @Test
    public void dryRunDoesNotDeliverAnalytics() {
        RecordingProvider provider = new RecordingProvider();
        BridgeeSDK sdk = new BridgeeSDK(RuntimeEnvironment.getApplication(), provider,
            "tenant-test", "test-only", true);
        sdk.deliverAttribution(new MatchResponse("TikTok", "paid_social", "Launch"));
        assertTrue(provider.events.isEmpty());
        assertTrue(provider.properties.isEmpty());
    }
    @Test public void repeatedDeliveryAfterSdkRecreationDoesNotRepeatCampaignEvents() {
        RecordingProvider provider=new RecordingProvider();
        new BridgeeSDK(RuntimeEnvironment.getApplication(),provider,"restart", "test-only",false).deliverAttribution(new MatchResponse("source","medium","campaign"));
        new BridgeeSDK(RuntimeEnvironment.getApplication(),provider,"restart", "test-only",false).deliverAttribution(new MatchResponse("source","medium","campaign"));
        assertEquals(2,provider.events.size());
    }
    @Test public void independentFactoryRetainsOriginalProviderAndTenant() {
        RecordingProvider first=new RecordingProvider(),next=new RecordingProvider();
        BridgeeSDK a=BridgeeSDK.create(RuntimeEnvironment.getApplication(),first,"first-tenant","synthetic",null);
        BridgeeSDK b=BridgeeSDK.create(RuntimeEnvironment.getApplication(),next,"next-tenant","synthetic",false);
        assertNotSame(a,b);a.deliverAttribution(new MatchResponse("source","cpc","campaign"));
        assertEquals(java.util.Arrays.asList("first_tenant_campaign_details","campaign_details"),first.events);assertTrue(next.events.isEmpty());
        b.deliverAttribution(new MatchResponse("source","cpc","campaign"));assertEquals(2,next.events.size());
    }
    @Test public void unmatchedTransportResultDoesNotClaimCampaignDelivery() {
        RecordingProvider provider=new RecordingProvider();BridgeeSDK sdk=BridgeeSDK.create(RuntimeEnvironment.getApplication(),provider,"late-capture","synthetic",false);
        final java.util.List<String> states=new java.util.ArrayList<>();
        BridgeeSDK.dispatchMatchFailure(new java.io.IOException("match_http_error:404"),new ResponseCallback<MatchResponse>() {
            public void ok(MatchResponse response){states.add(response.getMatchState());sdk.deliverAttribution(response);}
            public void error(Exception error){fail(error.getMessage());}
        });
        assertEquals(java.util.Arrays.asList("unmatched"),states);assertTrue(provider.events.isEmpty());
        sdk.deliverAttribution(new MatchResponse("source","cpc","late"));assertEquals(2,provider.events.size());
        final Exception quota=new java.io.IOException("match_http_error:402");
        BridgeeSDK.dispatchMatchFailure(quota,new ResponseCallback<MatchResponse>() {
            public void ok(MatchResponse response){fail("Quota error cannot become attribution");}
            public void error(Exception error){assertSame(quota,error);}
        });
    }
    @Test public void dryRunFirstOpenDoesNotPersistIdentityOrContactMatchApi() {
        RecordingProvider provider=new RecordingProvider();
        BridgeeSDK sdk=new BridgeeSDK(RuntimeEnvironment.getApplication(),provider,"dry-run", "test-only",true);
        final List<String> results=new ArrayList<>();
        sdk.firstOpenWithConsent(new MatchBundle(),true,false,new ResponseCallback<MatchResponse>() {
            public void ok(MatchResponse response){results.add(response.getUtmSource());}
            public void error(Exception error){fail(error.getMessage());}
        });
        assertEquals(java.util.Arrays.asList(""),results);
        assertFalse(new java.io.File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(),"bridgee-installations.db").exists());
        assertTrue(provider.events.isEmpty());
    }
    @Test
    public void deniedConsentAndNativeGoogleDoNotResolveOrDeliver() {
        RecordingProvider provider = new RecordingProvider();
        BridgeeSDK sdk = new BridgeeSDK(RuntimeEnvironment.getApplication(), provider, "tenant-test", "test-only", false);
        final List<String> results = new ArrayList<>();
        ResponseCallback<MatchResponse> callback = new ResponseCallback<MatchResponse>() {
            public void ok(MatchResponse response) { results.add(response.getUtmSource()); }
            public void error(Exception error) { results.add(error.getMessage()); }
        };
        sdk.firstOpenWithConsent(new MatchBundle(), false, false, callback);
        sdk.firstOpenWithConsent(new MatchBundle(), true, true, callback);
        assertEquals(java.util.Arrays.asList("attribution_consent_required", ""), results);
        assertTrue(provider.events.isEmpty());
        assertTrue(provider.properties.isEmpty());
    }
}
