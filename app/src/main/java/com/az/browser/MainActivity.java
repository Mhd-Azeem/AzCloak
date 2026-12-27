package com.az.browser;
import android.app.*;
import android.os.Bundle;
import android.graphics.Color;
import android.view.*;
import android.view.inputmethod.*;
import android.content.*;
import android.widget.*;
import org.mozilla.geckoview.*;
import java.util.ArrayList;

public class MainActivity extends Activity {
 static GeckoRuntime runtime;
 final ArrayList<Tab> tabs=new ArrayList<>();
 GeckoView view; EditText address; TextView count; LinearLayout root; int current=-1;
 static class Tab { GeckoSession session; String url="https://duckduckgo.com/"; boolean back,forward; }
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 @Override public void onCreate(Bundle b){super.onCreate(b);
 getWindow().setStatusBarColor(0xff101522); getWindow().setNavigationBarColor(0xff101522);
 root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff101522);
 view=new GeckoView(this);root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
 LinearLayout bar=new LinearLayout(this);bar.setPadding(dp(8),dp(4),dp(8),dp(4));
 address=new EditText(this);address.setSingleLine(true);address.setTextColor(Color.WHITE);address.setHintTextColor(0xffaab6cc);address.setHint("Search or enter URL");address.setTextSize(15);address.setImeOptions(EditorInfo.IME_ACTION_GO);address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
 bar.addView(address,new LinearLayout.LayoutParams(0,dp(48),1));button(bar,"Go",()->navigate(address.getText().toString()));root.addView(bar);
 LinearLayout dock=new LinearLayout(this);button(dock,"‹",()->{if(tab().back)tab().session.goBack();});button(dock,"›",()->{if(tab().forward)tab().session.goForward();});button(dock,"Home",()->navigate("https://duckduckgo.com/"));button(dock,"↻",()->tab().session.reload());count=button(dock,"Tabs",this::showTabs);button(dock,"+",()->addTab("https://duckduckgo.com/"));button(dock,"⚙",this::settings);root.addView(dock);setContentView(root);
 address.setOnEditorActionListener((v,id,event)->{if(id==EditorInfo.IME_ACTION_GO){navigate(address.getText().toString());return true;}return false;});
 if(runtime==null)runtime=GeckoRuntime.create(getApplicationContext());
 String start=getIntent().getDataString();addTab(start==null?"https://duckduckgo.com/":start);
 }
 Tab tab(){return tabs.get(current);}
 TextView button(LinearLayout row,String label,Runnable action){TextView t=new TextView(this);t.setText(label);t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER);t.setTextSize(16);t.setMinHeight(dp(48));t.setPadding(dp(9),0,dp(9),0);row.addView(t,new LinearLayout.LayoutParams(0,dp(48),1));t.setOnClickListener(v->action.run());return t;}
 void addTab(String url){Tab t=new Tab();t.url=normalize(url);tabs.add(t);select(tabs.size()-1);}
 String normalize(String raw){String s=raw.trim();if(s.startsWith("https://")||s.startsWith("http://"))return s;if(s.matches("[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}(/.*)?"))return "https://"+s;return "https://duckduckgo.com/?q="+android.net.Uri.encode(s);}
 boolean background(){return getPreferences(MODE_PRIVATE).getBoolean("background_tabs",false);}
 void settings(){new AlertDialog.Builder(this).setTitle("Tab settings").setMultiChoiceItems(new String[]{"Open new tabs in background"},new boolean[]{background()},(d,i,checked)->getPreferences(MODE_PRIVATE).edit().putBoolean("background_tabs",checked).apply()).setPositiveButton("Done",null).show();}
 GeckoSession makeSession(Tab t){GeckoSession session=new GeckoSession();session.setNavigationDelegate(new GeckoSession.NavigationDelegate(){
 @Override public void onCanGoBack(GeckoSession s,boolean can){t.back=can;}
 @Override public void onCanGoForward(GeckoSession s,boolean can){t.forward=can;}
 @Override public void onLocationChange(GeckoSession s,String url,java.util.List<GeckoSession.PermissionDelegate.ContentPermission> perms,Boolean gesture){if(url!=null){t.url=url;if(current>=0&&tab()==t&&!address.hasFocus())address.setText(url);}}
 @Override public GeckoResult<GeckoSession> onNewSession(GeckoSession source,String uri){Tab child=new Tab();child.url=uri==null?"about:blank":uri;child.session=makeSession(child);tabs.add(child);count.setText("Tabs "+tabs.size());boolean foreground=!background();GeckoSession result=child.session;view.post(()->{if(isDestroyed()||!tabs.contains(child))return;if(foreground&&current>=0&&tab()==t)select(tabs.indexOf(child));else result.setActive(false);});return GeckoResult.fromValue(result);}
 });return session;}
 void select(int index){if(current>=0){view.releaseSession();tab().session.setActive(false);}current=index;Tab t=tab();if(t.session==null){t.session=makeSession(t);t.session.open(runtime);view.setSession(t.session);t.session.loadUri(t.url);}else view.setSession(t.session);t.session.setActive(true);address.setText(t.url);count.setText("Tabs "+tabs.size());}
 void navigate(String raw){Tab t=tab();t.url=normalize(raw);address.setText(t.url);t.session.loadUri(t.url);((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);address.clearFocus();}
 void showTabs(){String[] items=new String[tabs.size()+1];for(int i=0;i<tabs.size();i++)items[i]=(i==current?"● ":"")+tabs.get(i).url;items[tabs.size()]="Close current tab";new AlertDialog.Builder(this).setTitle("Tabs").setItems(items,(d,i)->{if(i<tabs.size()){if(i!=current)select(i);}else closeTab();}).show();}
 void closeTab(){view.releaseSession();tab().session.close();tabs.remove(current);current=-1;if(tabs.isEmpty())addTab("https://duckduckgo.com/");else select(tabs.size()-1);}
 @Override public void onBackPressed(){if(current>=0&&tab().back)tab().session.goBack();else super.onBackPressed();}
 @Override protected void onDestroy(){if(view!=null)view.releaseSession();for(Tab t:tabs)if(t.session!=null)t.session.close();super.onDestroy();}
}