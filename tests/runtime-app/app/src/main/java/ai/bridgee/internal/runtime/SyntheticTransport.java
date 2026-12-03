package ai.bridgee.internal.runtime;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
final class SyntheticTransport implements URLStreamHandlerFactory {
 int count=0; boolean valid=true; String identity;
 SyntheticTransport(String expectedIdentity){identity=expectedIdentity;}
 public URLStreamHandler createURLStreamHandler(String protocol){
  if(!"http".equals(protocol)&&!"https".equals(protocol))return null;
  return new URLStreamHandler(){protected URLConnection openConnection(URL url){return new Connection(url);}};
 }
 private final class Connection extends HttpURLConnection {
  private final ByteArrayOutputStream body=new ByteArrayOutputStream(); private boolean checked;
  Connection(URL url){super(url);}
  public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
  public OutputStream getOutputStream(){return body;}
  public int getResponseCode() throws IOException {
   if(!checked){checked=true;
    synchronized(SyntheticTransport.this){
     count++;
     try {
      JSONObject payload=new JSONObject(body.toString("UTF-8"));String id=payload.getString("installation_id");
      String token=android.util.Base64.encodeToString("synthetic-runtime;synthetic-not-a-credential".getBytes(StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);
      boolean accepted="https://api.bridgee.ai/match".equals(url.toString()) && "POST".equals(getRequestMethod()) && token.equals(getRequestProperty("x-tenant-token")) && Boolean.TRUE.equals(payload.get("consent_granted")) && id.matches("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}") && (identity==null||identity.equals(id));
      valid=valid&&accepted;if(!accepted)throw new IOException("fixture_request_rejected");identity=id;
      responseCode=count==1?404:200;
     }catch(Exception e){valid=false;throw new IOException("fixture_request_rejected");}
    }
   }
   return responseCode;
  }
  public InputStream getInputStream() throws IOException {
   getResponseCode();return new ByteArrayInputStream("{\"utm_source\":\"fixture-source\",\"utm_medium\":\"fixture-medium\",\"utm_campaign\":\"fixture-campaign\"}".getBytes(StandardCharsets.UTF_8));
  }
 }
}
