using Microsoft.Web.WebView2.WinForms;
using Microsoft.Web.WebView2.Core;
using System.Drawing;
using System.Windows.Forms;
internal static class Program {
 [STAThread] static void Main(){ApplicationConfiguration.Initialize();Application.Run(new Browser());}
}
sealed class Browser : Form {
 readonly TabControl tabs=new(){Dock=DockStyle.Fill};
 readonly TextBox address=new(){Dock=DockStyle.Fill};
 readonly string folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"AZBrowser");
 readonly string home="https://duckduckgo.com/";
 bool background;
 WebView2? Active=>tabs.SelectedTab?.Controls.OfType<WebView2>().FirstOrDefault();
 public Browser(){
 Text="AZ Browser";Width=1100;Height=750;MinimumSize=new Size(480,320);Directory.CreateDirectory(folder);
 background=File.Exists(Path.Combine(folder,"background-tabs"));
 var bar=new TableLayoutPanel(){Dock=DockStyle.Top,Height=40,ColumnCount=7};
 for(int i=0;i<7;i++)bar.ColumnStyles.Add(new ColumnStyle(i==3?SizeType.Percent:SizeType.Absolute,i==3?100:64));
 void B(string label,int i,Action a){var b=new Button(){Text=label,Dock=DockStyle.Fill};b.Click+=(_,_)=>a();bar.Controls.Add(b,i,0);}
 B("Back",0,()=>{if(Active?.CoreWebView2?.CanGoBack==true)Active.CoreWebView2.GoBack();});B("Next",1,()=>{if(Active?.CoreWebView2?.CanGoForward==true)Active.CoreWebView2.GoForward();});B("Reload",2,()=>Active?.CoreWebView2?.Reload());bar.Controls.Add(address,3,0);B("Go",4,Navigate);B("+ Tab",5,()=>Open(home,true));B("Settings",6,Settings);
 Controls.Add(tabs);Controls.Add(bar);address.KeyDown+=(_,e)=>{if(e.KeyCode==Keys.Enter){e.SuppressKeyPress=true;Navigate();}};
 tabs.SelectedIndexChanged+=(_,_)=>address.Text=Active?.Source?.ToString()??"";
 var menu=new ContextMenuStrip();menu.Items.Add("Close tab",null,(_,_)=>{if(tabs.SelectedTab is TabPage p){tabs.TabPages.Remove(p);p.Dispose();if(tabs.TabCount==0)Open(home,true);}});tabs.ContextMenuStrip=menu;
 Shown+=(_,_)=>Open(home,true);
 }
 void Settings(){using var d=new Form(){Text="Tab settings",Width=420,Height=150,StartPosition=FormStartPosition.CenterParent,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false};var c=new CheckBox(){Text="Open new tabs in background",Checked=background,AutoSize=true,Left=20,Top=20};c.CheckedChanged+=(_,_)=>{background=c.Checked;var p=Path.Combine(folder,"background-tabs");if(background)File.WriteAllText(p,"true");else File.Delete(p);};d.Controls.Add(c);d.ShowDialog(this);}
 static string Normalize(string raw){var s=raw.Trim();if(Uri.TryCreate(s,UriKind.Absolute,out var u)&&(u.Scheme=="https"||u.Scheme=="http"))return u.AbsoluteUri;if(!s.Contains(' ')&&s.Contains('.')&&Uri.TryCreate("https://"+s,UriKind.Absolute,out u))return u.AbsoluteUri;return "https://duckduckgo.com/?q="+Uri.EscapeDataString(s);}
 void Navigate(){if(Active?.CoreWebView2!=null)Active.CoreWebView2.Navigate(Normalize(address.Text));}
 async void Open(string url,bool focus){try{await AddTab(url,focus);}catch(Exception e){MessageBox.Show("Unable to initialize browser: "+e.Message);}}
 async Task<WebView2> AddTab(string? url,bool focus){
 var p=new TabPage("New tab");var w=new WebView2(){Dock=DockStyle.Fill};p.Controls.Add(w);var old=tabs.SelectedTab;tabs.TabPages.Add(p);if(focus||old==null)tabs.SelectedTab=p;else tabs.SelectedTab=old;
 try{
 var env=await CoreWebView2Environment.CreateAsync(null,Path.Combine(folder,"WebData"));await w.EnsureCoreWebView2Async(env);
 w.CoreWebView2.Settings.AreHostObjectsAllowed=false;w.CoreWebView2.Settings.IsWebMessageEnabled=false;
 w.CoreWebView2.PermissionRequested+=(_,e)=>e.State=CoreWebView2PermissionState.Deny;
 w.CoreWebView2.SourceChanged+=(_,_)=>{if(tabs.SelectedTab==p)address.Text=w.Source?.ToString()??"";};
 w.CoreWebView2.DocumentTitleChanged+=(_,_)=>p.Text=string.IsNullOrWhiteSpace(w.CoreWebView2.DocumentTitle)?"New tab":w.CoreWebView2.DocumentTitle;
 w.CoreWebView2.NewWindowRequested+=async (_,e)=>{var def=e.GetDeferral();try{if(!e.IsUserInitiated){e.Handled=true;return;}var child=await AddTab(null,!background&&tabs.SelectedTab==p);e.NewWindow=child.CoreWebView2;}catch{e.Handled=true;}finally{def.Complete();}};
 if(url!=null)w.CoreWebView2.Navigate(url);return w;
 }catch{tabs.TabPages.Remove(p);p.Dispose();throw;}
 }
}