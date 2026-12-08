package com.opencheps.ai;
import android.os.Bundle;import android.text.InputType;import android.graphics.Color;import android.graphics.drawable.GradientDrawable;import android.view.ViewGroup;import android.widget.*;import androidx.appcompat.app.AppCompatActivity;
public class AiSettingsActivity extends AppCompatActivity{
 private EditText gemini,openai,groq,router,openaiModel,groqModel,routerModel;
 @Override protected void onCreate(Bundle b){super.onCreate(b);ScrollView sc=new ScrollView(this);sc.setBackgroundColor(0xff0b1020);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(22),dp(20),dp(24));sc.addView(root);setContentView(sc);
  root.addView(label("AI vision providers",24,Color.WHITE,true));root.addView(label("API keys encrypted on this device with Android Keystore. Never commit keys to GitHub.",12,0xffa7b6ca,false));
  root.addView(label("Fallback order: Gemini 3.8 → 3.6 → 3.5 Flash → OpenAI → Groq → OpenRouter",13,0xff5eead4,true));
  gemini=key(root,"Gemini API key","gemini");openai=key(root,"OpenAI API key","openai");openaiModel=field(root,"OpenAI vision model","openai_model","gpt-5.4-mini");
  groq=key(root,"Groq API key","groq");groqModel=field(root,"Groq vision model","groq_model","qwen/qwen3.8-27b");
  router=key(root,"OpenRouter API key","openrouter");routerModel=field(root,"OpenRouter vision model","openrouter_model","openai/gpt-5.4-mini");
  Button save=new Button(this);save.setText("Save encrypted settings");root.addView(save,params());save.setOnClickListener(v->save());
  root.addView(label("Vision fallback only runs after a stable board change; it is not a continuous video stream.",11,0xff8292a8,false));
 }
 private EditText key(LinearLayout r,String label,String id){EditText e=field(r,label,id,"");e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);e.setText(AiKeyVault.getKey(this,id));return e;}
 private EditText field(LinearLayout r,String title,String id,String hint){r.addView(label(title,13,0xffd9e4f2,true),params());EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(-1);e.setHintTextColor(0xff8292a8);e.setHint(hint);e.setPadding(dp(12),dp(8),dp(12),dp(8));e.setBackground(round(0xff172338));r.addView(e,new LinearLayout.LayoutParams(-1,dp(48)));if(!id.endsWith("_model"))e.setText(AiKeyVault.getKey(this,id));else e.setText(AiKeyVault.getModel(this,id,hint));return e;}
 private TextView label(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(null,1);return t;}
 private LinearLayout.LayoutParams params(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(12);return p;}
 private GradientDrawable round(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));return d;}
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private void save(){try{AiKeyVault.saveKey(this,"gemini",gemini.getText().toString());AiKeyVault.saveKey(this,"openai",openai.getText().toString());AiKeyVault.saveKey(this,"groq",groq.getText().toString());AiKeyVault.saveKey(this,"openrouter",router.getText().toString());AiKeyVault.saveModel(this,"openai_model",openaiModel.getText().toString());AiKeyVault.saveModel(this,"groq_model",groqModel.getText().toString());AiKeyVault.saveModel(this,"openrouter_model",routerModel.getText().toString());Toast.makeText(this,"Saved securely",0).show();finish();}catch(Exception e){Toast.makeText(this,"Save failed: "+e.getMessage(),1).show();}}
}
