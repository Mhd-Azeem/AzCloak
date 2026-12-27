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
 GeckoView view; EditText address; TextView count; LinearLayout root, home; FrameLayout content; ScrollView overview; int current=-1;
 static final String HOME="about:blank"; static final int BG=0xff101522, PANEL=0xff202a3a;
 android.graphics.drawable.GradientDrawable shape(int color,int radius){android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
 static class Tab { GeckoSession session; String url=HOME; String title="New tab"; boolean back,forward; }
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 @Override public void onCreate(Bundle b){super.onCreate(b);
 getWindow().setStatusBarColor(0xff101522); getWindow().setNavigationBarColor(0xff101522);
 root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff101522);
 view=new GeckoView(this);
 LinearLayout bar=new LinearLayout(this);bar.setPadding(dp(8),dp(4),dp(8),dp(4));
 address=new EditText(this);address.setSingleLine(true);address.setTextColor(Color.WHITE);address.setHintTextColor(0xffaab6cc);address.setHint("Search or enter URL");address.setTextSize(15);address.setImeOptions(EditorInfo.IME_ACTION_GO);address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
 address.setBackground(shape(PANEL,24));address.setPadding(dp(16),0,dp(12),0);bar.addView(address,new LinearLayout.LayoutParams(0,dp(48),1));button(bar,"→",()->navigate(address.getText().toString())).setContentDescription("Go");root.addView(bar);
 LinearLayout dock=new LinearLayout(this);button(dock,"‹",()->{if(tab().session!=null&&tab().back)tab().session.goBack();});button(dock,"›",()->{if(tab().session!=null&&tab().forward)tab().session.goForward();});button(dock,"⌂",()->navigate(HOME));button(dock,"↻",()->{if(tab().session!=null)tab().session.reload();});count=button(dock,"▣",this::showTabs);button(dock,"+",()->addTab(HOME));button(dock,"⚙",this::settings);root.addView(dock);
 content=new FrameLayout(this);root.addView(content,new LinearLayout.LayoutParams(-1,0,1));content.addView(view,new FrameLayout.LayoutParams(-1,-1));makeHome();setContentView(root);
 root.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;});root.requestApplyInsets();
 address.setOnEditorActionListener((v,id,event)->{if(id==EditorInfo.IME_ACTION_GO){navigate(address.getText().toString());return true;}return false;});
 
 String start=getIntent().getDataString();addTab(start==null?HOME:start);
 }
 Tab tab(){return tabs.get(current);}
 TextView button(LinearLayout row,String label,Runnable action){TextView t=new TextView(this);t.setText(label);t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER);t.setTextSize(16);t.setMinHeight(dp(48));t.setPadding(dp(9),0,dp(9),0);row.addView(t,new LinearLayout.LayoutParams(0,dp(48),1));t.setOnClickListener(v->action.run());return t;}
 void addTab(String url){Tab t=new Tab();t.url=HOME.equals(url)?HOME:normalize(url);tabs.add(t);select(tabs.size()-1);}
 String normalize(String raw){String s=raw.trim();if(s.isEmpty()||HOME.equals(s))return HOME;if(s.startsWith("https://")||s.startsWith("http://"))return s;if(s.matches("[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}(/.*)?"))return "https://"+s;return "https://duckduckgo.com/?q="+android.net.Uri.encode(s);}
 boolean background(){return getPreferences(MODE_PRIVATE).getBoolean("background_tabs",false);}
 void settings(){new AlertDialog.Builder(this).setTitle("Tab settings").setMultiChoiceItems(new String[]{"Open new tabs in background"},new boolean[]{background()},(d,i,checked)->getPreferences(MODE_PRIVATE).edit().putBoolean("background_tabs",checked).apply()).setPositiveButton("Done",null).show();}
 GeckoSession makeSession(Tab t){GeckoSession session=new GeckoSession();session.setContentDelegate(new GeckoSession.ContentDelegate(){@Override public void onTitleChange(GeckoSession s,String title){t.title=title==null||title.isEmpty()?t.url:title;}});session.setNavigationDelegate(new GeckoSession.NavigationDelegate(){
 @Override public void onCanGoBack(GeckoSession s,boolean can){t.back=can;}
 @Override public void onCanGoForward(GeckoSession s,boolean can){t.forward=can;}
 @Override public void onLocationChange(GeckoSession s,String url,java.util.List<GeckoSession.PermissionDelegate.ContentPermission> perms,Boolean gesture){if(url!=null){t.url=url;if(current>=0&&tab()==t&&!address.hasFocus())address.setText(url);}}
 @Override public GeckoResult<GeckoSession> onNewSession(GeckoSession source,String uri){Tab child=new Tab();child.url=uri==null?"about:blank":uri;child.session=makeSession(child);tabs.add(child);updateCount();boolean foreground=!background();GeckoSession result=child.session;view.post(()->{if(isDestroyed()||!tabs.contains(child))return;if(foreground&&current>=0&&tab()==t)select(tabs.indexOf(child));else result.setActive(false);});return GeckoResult.fromValue(result);}
 });return session;}
 void makeHome(){home=new LinearLayout(this);home.setOrientation(LinearLayout.VERTICAL);home.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);home.setPadding(dp(24),dp(48),dp(24),dp(20));home.setBackgroundColor(BG);ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.nexus);home.addView(logo,new LinearLayout.LayoutParams(dp(84),dp(84)));TextView title=new TextView(this);title.setText("AZ Browser");title.setTextColor(Color.WHITE);title.setTextSize(28);title.setGravity(Gravity.CENTER);home.addView(title);TextView tag=new TextView(this);tag.setText("Your web. Your rules.");tag.setTextColor(0xffaab6cc);home.addView(tag);
 EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(Color.WHITE);search.setHintTextColor(0xffaab6cc);search.setHint("Search the web");search.setBackground(shape(PANEL,26));search.setPadding(dp(18),0,dp(18),0);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(52));sp.topMargin=dp(30);home.addView(search,sp);search.setOnEditorActionListener((v,id,e)->{if(id==EditorInfo.IME_ACTION_SEARCH){navigate(search.getText().toString());return true;}return false;});
 LinearLayout links=new LinearLayout(this);links.setPadding(0,dp(20),0,0);home.addView(links,new LinearLayout.LayoutParams(-1,-2));button(links,"Google",()->navigate("https://google.com"));button(links,"YouTube",()->navigate("https://youtube.com"));button(links,"GitHub",()->navigate("https://github.com"));content.addView(home,new FrameLayout.LayoutParams(-1,-1));}
 void ensureRuntime(){if(runtime==null)runtime=GeckoRuntime.create(getApplicationContext());}
 void updateCount(){count.setText("▣ "+tabs.size());}
 void detach(){if(current>=0&&tab().session!=null){view.releaseSession();tab().session.setActive(false);}}
 void render(){Tab t=tab();boolean local=HOME.equals(t.url)&&t.session==null;home.setVisibility(local?View.VISIBLE:View.GONE);view.setVisibility(local?View.GONE:View.VISIBLE);address.setText(local?"":t.url);updateCount();if(!local){ensureRuntime();if(t.session==null){t.session=makeSession(t);t.session.open(runtime);view.setSession(t.session);t.session.loadUri(t.url);}else{view.setSession(t.session);t.session.setActive(true);}}}
 void select(int index){hideOverview();detach();current=index;render();}
 void navigate(String raw){String url=normalize(raw);Tab t=tab();if(HOME.equals(url)){detach();if(t.session!=null){t.session.close();t.session=null;}t.url=HOME;t.title="New tab";t.back=false;t.forward=false;render();}else if(t.session==null){t.url=url;render();}else{t.url=url;address.setText(url);t.session.loadUri(url);}View focus=getCurrentFocus();if(focus!=null){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}
 void hideOverview(){if(overview!=null){content.removeView(overview);overview=null;}}
 void showTabs(){if(overview!=null){hideOverview();return;}overview=new ScrollView(this);overview.setFillViewport(true);overview.setBackgroundColor(BG);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setPadding(dp(12),dp(12),dp(12),dp(12));overview.addView(list);LinearLayout header=new LinearLayout(this);button(header,"+ New tab",()->addTab(HOME));button(header,"✓",this::hideOverview).setContentDescription("Done");list.addView(header);for(int i=0;i<tabs.size();i+=2){LinearLayout row=new LinearLayout(this);list.addView(row);for(int j=i;j<Math.min(i+2,tabs.size());j++){final Tab item=tabs.get(j);LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(12),dp(8),dp(12),dp(12));card.setBackground(shape(j==current?0xff344d71:PANEL,14));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,dp(170),1);cp.setMargins(dp(4),dp(6),dp(4),dp(6));row.addView(card,cp);LinearLayout top=new LinearLayout(this);TextView label=new TextView(this);label.setText(item.title);label.setTextColor(Color.WHITE);label.setMaxLines(1);label.setEllipsize(android.text.TextUtils.TruncateAt.END);top.addView(label,new LinearLayout.LayoutParams(0,dp(40),3));button(top,"×",()->closeItem(item)).setContentDescription("Close tab");card.addView(top);TextView preview=new TextView(this);preview.setText(HOME.equals(item.url)?"⌂ New tab":item.url);preview.setTextColor(0xffb5c5de);preview.setMaxLines(4);preview.setGravity(Gravity.CENTER);preview.setBackground(shape(BG,10));card.addView(preview,new LinearLayout.LayoutParams(-1,0,1));preview.setOnClickListener(v->select(tabs.indexOf(item)));label.setOnClickListener(v->select(tabs.indexOf(item)));}if(i+1==tabs.size())row.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));}content.addView(overview,new FrameLayout.LayoutParams(-1,-1));}
 void closeItem(Tab item){int idx=tabs.indexOf(item);if(idx<0)return;boolean active=idx==current;if(active)detach();if(item.session!=null)item.session.close();tabs.remove(idx);if(active){current=-1;if(tabs.isEmpty())addTab(HOME);else select(Math.min(idx,tabs.size()-1));}else{if(idx<current)current--;updateCount();}hideOverview();showTabs();}
 @Override public void onBackPressed(){if(overview!=null){hideOverview();return;}if(current>=0&&tab().session!=null&&tab().back)tab().session.goBack();else super.onBackPressed();}
 @Override protected void onDestroy(){if(view!=null&&current>=0&&tab().session!=null)view.releaseSession();for(Tab t:tabs)if(t.session!=null)t.session.close();super.onDestroy();}
}