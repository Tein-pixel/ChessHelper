package com.opencheps.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Base64;
import android.util.Log;
import com.opencheps.util.Side;
import com.opencheps.vision.BoardDetector;
import com.opencheps.vision.FenBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

public final class VisionFallbackClient {
 private static final String TAG="ChessHelper/Vision"; private final Context ctx;
 public static final class Position {
  public final char[][] grid; public final Side bottomSide,sideToMove; public final float confidence;
  Position(char[][] g,Side b,Side s,float c){grid=g;bottomSide=b;sideToMove=s;confidence=c;}
 }
 public VisionFallbackClient(Context c){ctx=c.getApplicationContext();}
 public boolean hasConfiguredKey(){return !AiKeyVault.getKey(ctx,"gemini").isEmpty()||!AiKeyVault.getKey(ctx,"openai").isEmpty()||!AiKeyVault.getKey(ctx,"groq").isEmpty()||!AiKeyVault.getKey(ctx,"openrouter").isEmpty();}
 public String boardHash(Bitmap b,BoardDetector.Board board){
  CRC32 crc=new CRC32();int l=Math.max(0,board.left),t=Math.max(0,board.top),s=Math.min(board.side,Math.min(b.getWidth()-l,b.getHeight()-t));if(s<1)return "";
  for(int y=0;y<24;y++)for(int x=0;x<24;x++){int p=b.getPixel(l+x*s/24,t+y*s/24);crc.update(p>>16&255);crc.update(p>>8&255);crc.update(p&255);}return Long.toHexString(crc.getValue());
 }
 public Position readPosition(Bitmap source,BoardDetector.Board board,Side defaultStm){
  if(source==null||board==null||!hasConfiguredKey())return null;Bitmap crop=null,scaled=null;
  try{
   int l=Math.max(0,board.left),t=Math.max(0,board.top),s=Math.min(board.side,Math.min(source.getWidth()-l,source.getHeight()-t));if(s<64)return null;
   crop=Bitmap.createBitmap(source,l,t,s,s);scaled=Bitmap.createScaledBitmap(crop,640,640,true);
   ByteArrayOutputStream out=new ByteArrayOutputStream();scaled.compress(Bitmap.CompressFormat.JPEG,88,out);
   String image=Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
   String prompt="Read this digital chessboard. Return ONLY JSON keys rows,bottom_side,side_to_move,confidence. rows exactly 8 strings of 8 chars, screen top-to-bottom, left-to-right. White uppercase KQRBNP, black lowercase kqrbnp, empty '.'. bottom_side WHITE/BLACK. side_to_move WHITE/BLACK/UNKNOWN; use UNKNOWN unless clear turn indicator visible. confidence 0..1. Do not invent pieces.";
   String key=AiKeyVault.getKey(ctx,"gemini");
   if(!key.isEmpty())for(String model:new String[]{"gemini-3.8-flash","gemini-3.6-flash","gemini-3.5-flash"})try{
    Position p=parse(gemini(model,key,prompt,image),defaultStm);if(p!=null)return p;
   }catch(Exception e){Log.w(TAG,model+" failed: "+e.getMessage());}
   String k=AiKeyVault.getKey(ctx,"openai");if(!k.isEmpty())try{Position p=parse(chat("https://api.openai.com/v1/chat/completions",k,AiKeyVault.getModel(ctx,"openai","gpt-5.4-mini"),prompt,image),defaultStm);if(p!=null)return p;}catch(Exception e){Log.w(TAG,"OpenAI: "+e.getMessage());}
   k=AiKeyVault.getKey(ctx,"groq");if(!k.isEmpty())try{Position p=parse(chat("https://api.groq.com/openai/v1/chat/completions",k,AiKeyVault.getModel(ctx,"groq","qwen/qwen3.8-27b"),prompt,image),defaultStm);if(p!=null)return p;}catch(Exception e){Log.w(TAG,"Groq: "+e.getMessage());}
   k=AiKeyVault.getKey(ctx,"openrouter");if(!k.isEmpty())try{Position p=parse(chat("https://openrouter.ai/api/v1/chat/completions",k,AiKeyVault.getModel(ctx,"openrouter","openai/gpt-5.4-mini"),prompt,image),defaultStm);if(p!=null)return p;}catch(Exception e){Log.w(TAG,"OpenRouter: "+e.getMessage());}
  }catch(Exception e){Log.e(TAG,"vision request failed",e);}finally{if(scaled!=null&&!scaled.isRecycled())scaled.recycle();if(crop!=null&&!crop.isRecycled())crop.recycle();}
  return null;
 }
 private String gemini(String model,String key,String prompt,String img)throws Exception{
  JSONArray parts=new JSONArray().put(new JSONObject().put("text",prompt)).put(new JSONObject().put("inline_data",new JSONObject().put("mime_type","image/jpeg").put("data",img)));
  JSONObject body=new JSONObject().put("contents",new JSONArray().put(new JSONObject().put("parts",parts))).put("generationConfig",new JSONObject().put("temperature",0).put("responseMimeType","application/json"));
  JSONObject r=post("https://generativelanguage.googleapis.com/v1beta/models/"+model+":generateContent?key="+key,body,null);
  JSONArray a=r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");StringBuilder b=new StringBuilder();for(int i=0;i<a.length();i++)b.append(a.getJSONObject(i).optString("text",""));return b.toString();
 }
 private String chat(String url,String key,String model,String prompt,String img)throws Exception{
  JSONArray content=new JSONArray().put(new JSONObject().put("type","text").put("text",prompt)).put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url","data:image/jpeg;base64,"+img)));
  JSONObject body=new JSONObject().put("model",model).put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content",content))).put("max_tokens",500);
  JSONObject h=new JSONObject().put("Authorization","Bearer "+key);JSONObject r=post(url,body,h);Object c=r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").opt("content");return c instanceof String?(String)c:"";
 }
 private JSONObject post(String url,JSONObject body,JSONObject headers)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();try{
   c.setRequestMethod("POST");c.setConnectTimeout(5000);c.setReadTimeout(10000);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
   if(headers!=null){java.util.Iterator<String> it=headers.keys();while(it.hasNext()){String k=it.next();c.setRequestProperty(k,headers.getString(k));}}
   c.getOutputStream().write(body.toString().getBytes(StandardCharsets.UTF_8));int code=c.getResponseCode();InputStream in=code>=200&&code<300?c.getInputStream():c.getErrorStream();if(in==null)throw new IOException("HTTP "+code);
   ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n,total=0;while((n=in.read(buf))!=-1){total+=n;if(total>1048576)throw new IOException("response too large");out.write(buf,0,n);}in.close();
   if(code<200||code>=300)throw new IOException("HTTP "+code+" "+out.toString("UTF-8"));return new JSONObject(out.toString("UTF-8"));
  }finally{c.disconnect();}
 }
 private Position parse(String raw,Side fallback){
  try{int a=raw.indexOf('{'),z=raw.lastIndexOf('}');if(a<0||z<=a)return null;JSONObject o=new JSONObject(raw.substring(a,z+1));JSONArray rows=o.getJSONArray("rows");if(rows.length()!=8)return null;
   char[][] g=new char[8][8];String allowed="kqrbnpKQRBNP.";for(int r=0;r<8;r++){String row=rows.getString(r);if(row.length()!=8)return null;for(int f=0;f<8;f++){char p=row.charAt(f);if(allowed.indexOf(p)<0)return null;g[r][f]=p;}}
   Side bottom="BLACK".equalsIgnoreCase(o.optString("bottom_side"))?Side.BLACK:Side.WHITE;char[][] standard=bottom==Side.BLACK?FenBuilder.flip(g):g;FenBuilder.Validation v=FenBuilder.validate(standard);
   float confidence=(float)o.optDouble("confidence",0);if(!v.ok||confidence<0.88f)return null;
   String stm=o.optString("side_to_move","UNKNOWN");Side side="WHITE".equalsIgnoreCase(stm)?Side.WHITE:"BLACK".equalsIgnoreCase(stm)?Side.BLACK:fallback;
   return new Position(g,bottom,side,confidence);
  }catch(Exception e){Log.w(TAG,"bad position JSON: "+e.getMessage());return null;}
 }
}
