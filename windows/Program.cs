using Microsoft.Web.WebView2.WinForms;
using Microsoft.Web.WebView2.Core;
using System.Drawing;
using System.Windows.Forms;

internal static class Program {
 [STAThread] static void Main(){ApplicationConfiguration.Initialize();Application.Run(new Browser());}
}

sealed class Browser : Form {
 static readonly Color Background=Color.FromArgb(21,25,33), PanelColor=Color.FromArgb(37,43,54), Foreground=Color.FromArgb(224,231,239), Muted=Color.FromArgb(170,182,200), Accent=Color.FromArgb(19,220,203);
 const string Home="az:home";
 readonly TabControl tabs=new(){Dock=DockStyle.Fill,DrawMode=TabDrawMode.OwnerDrawFixed,SizeMode=TabSizeMode.Fixed,ItemSize=new Size(178,34),Padding=new Point(8,3)};
 readonly TextBox address=new(){Dock=DockStyle.Fill,BorderStyle=BorderStyle.None,BackColor=PanelColor,ForeColor=Foreground,PlaceholderText="Search or enter URL"};
 readonly TableLayoutPanel bar=new(){Dock=DockStyle.Top,Height=46,ColumnCount=8,RowCount=1,BackColor=Background,Padding=new Padding(4,3,4,3)};
 readonly ToolTip hints=new();
 readonly string folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"AZBrowser");
 readonly Button back, forward, reload;
 Task<CoreWebView2Environment>? environment;
 bool background;
 WebView2? Active=>tabs.SelectedTab?.Controls.OfType<WebView2>().FirstOrDefault();

 public Browser(){
  Text="AZ Browser";AutoScaleMode=AutoScaleMode.Dpi;Width=1100;Height=750;MinimumSize=new Size(480,320);BackColor=Background;ForeColor=Foreground;Font=new Font("Segoe UI",10);KeyPreview=true;
  Directory.CreateDirectory(folder);background=File.Exists(Path.Combine(folder,"background-tabs"));
  for(int i=0;i<8;i++)bar.ColumnStyles.Add(new ColumnStyle(i==4?SizeType.Percent:SizeType.Absolute,i==4?100:42));
  bar.RowStyles.Add(new RowStyle(SizeType.Percent,100));
  back=AddButton("‹","Back",0,()=>{if(Active?.CoreWebView2?.CanGoBack==true)Active.CoreWebView2.GoBack();});
  forward=AddButton("›","Forward",1,()=>{if(Active?.CoreWebView2?.CanGoForward==true)Active.CoreWebView2.GoForward();});
  reload=AddButton("↻","Reload",2,()=>{if(Active?.CoreWebView2!=null&&Active.Source?.ToString()!="about:blank")Active.CoreWebView2.Reload();});
  AddButton("⌂","Home",3,()=>GoHome(Active));
  var input=new Panel{Dock=DockStyle.Fill,BackColor=PanelColor,Padding=new Padding(12,10,8,0),Margin=new Padding(3,3,3,3)};
  input.Controls.Add(address);bar.Controls.Add(input,4,0);
  AddButton("→","Go",5,Navigate);AddButton("+","New tab",6,()=>Open(Home,true));AddButton("⋮","Settings",7,Settings);
  Controls.Add(tabs);
  address.KeyDown+=(_,e)=>{if(e.KeyCode==Keys.Enter){e.SuppressKeyPress=true;Navigate();}};
  tabs.DrawItem+=DrawTab;
  tabs.MouseDown+=(_,e)=>{if(e.Button!=MouseButtons.Left)return;for(int i=0;i<tabs.TabCount;i++){var r=tabs.GetTabRect(i);if(CloseRect(r).Contains(e.Location)){CloseTab(tabs.TabPages[i]);break;}}};
  tabs.SelectedIndexChanged+=(_,_)=>RefreshActive();
  var menu=new ContextMenuStrip();menu.Items.Add("New tab",null,(_,_)=>Open(Home,true));menu.Items.Add("Close current tab",null,(_,_)=>CloseTab(tabs.SelectedTab));tabs.ContextMenuStrip=menu;
  KeyDown+=(_,e)=>{if(!e.Control)return;switch(e.KeyCode){case Keys.L:address.Focus();address.SelectAll();break;case Keys.T:Open(Home,true);break;case Keys.W:CloseTab(tabs.SelectedTab);break;default:return;}e.Handled=true;e.SuppressKeyPress=true;};
  Shown+=(_,_)=>Open(Home,true);
 }

 Button AddButton(string glyph,string label,int column,Action action){
  var button=new Button{Text=glyph,AccessibleName=label,AccessibleDescription=label,Dock=DockStyle.Fill,FlatStyle=FlatStyle.Flat,BackColor=Background,ForeColor=Foreground,Font=new Font("Segoe UI Symbol",17),Margin=new Padding(2,2,2,2),TabStop=true};
  button.FlatAppearance.BorderSize=0;button.FlatAppearance.MouseOverBackColor=PanelColor;button.FlatAppearance.MouseDownBackColor=Color.FromArgb(60,72,87);
  hints.SetToolTip(button,label);button.Click+=(_,_)=>action();bar.Controls.Add(button,column,0);return button;
 }

 static Rectangle CloseRect(Rectangle rectangle)=>new(rectangle.Right-29,rectangle.Y+4,25,rectangle.Height-8);
 void DrawTab(object? sender,DrawItemEventArgs e){
  if(e.Index<0||e.Index>=tabs.TabCount)return;
  var rect=e.Bounds;bool selected=e.Index==tabs.SelectedIndex;
  using var fill=new SolidBrush(selected?PanelColor:Background);
  e.Graphics.FillRectangle(fill,rect);
  using var line=new Pen(selected?Accent:PanelColor,selected?2:1);
  e.Graphics.DrawLine(line,rect.Left+3,rect.Bottom-2,rect.Right-3,rect.Bottom-2);
  var textRect=new Rectangle(rect.Left+12,rect.Y,Math.Max(1,rect.Width-43),rect.Height);
  TextRenderer.DrawText(e.Graphics,tabs.TabPages[e.Index].Text,Font,textRect,selected?Foreground:Muted,TextFormatFlags.VerticalCenter|TextFormatFlags.EndEllipsis|TextFormatFlags.SingleLine|TextFormatFlags.NoPrefix);
  TextRenderer.DrawText(e.Graphics,"×",Font,CloseRect(rect),selected?Foreground:Muted,TextFormatFlags.VerticalCenter|TextFormatFlags.HorizontalCenter|TextFormatFlags.SingleLine);
 }

 void RefreshActive(){
  if(tabs.SelectedTab is TabPage p){
   if(bar.Parent!=p){bar.Parent=p;bar.BringToFront();}
   var source=Active?.Source?.ToString();address.Text=source==null||source=="about:blank"?"":source;
  }
  UpdateNavigation();tabs.Invalidate();
 }
 void UpdateNavigation(){
  back.Enabled=Active?.CoreWebView2?.CanGoBack==true;forward.Enabled=Active?.CoreWebView2?.CanGoForward==true;reload.Enabled=Active?.CoreWebView2!=null&&Active?.Source?.ToString()!="about:blank";
 }
 void CloseTab(TabPage? page){
  if(page==null)return;bool current=tabs.SelectedTab==page;
  if(bar.Parent==page)bar.Parent=null;
  tabs.TabPages.Remove(page);page.Dispose();
  if(tabs.TabCount==0)Open(Home,true);else if(current)RefreshActive();
 }
 void Settings(){
  using var d=new Form(){Text="Browser settings",Width=450,Height=170,StartPosition=FormStartPosition.CenterParent,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false,BackColor=Background,ForeColor=Foreground,Font=Font};
  var c=new CheckBox(){Text="Open new tabs in background",Checked=background,AutoSize=true,Left=20,Top=20};
  c.CheckedChanged+=(_,_)=>{background=c.Checked;var p=Path.Combine(folder,"background-tabs");if(background)File.WriteAllText(p,"true");else File.Delete(p);};d.Controls.Add(c);
  var done=new Button{Text="Done",ForeColor=Foreground,BackColor=PanelColor,FlatStyle=FlatStyle.Flat,Width=100,Height=32,Left=320,Top=75,DialogResult=DialogResult.OK};d.Controls.Add(done);d.AcceptButton=done;d.ShowDialog(this);
 }
 static string Normalize(string raw){var s=raw.Trim();if(s.Length==0)return Home;if(Uri.TryCreate(s,UriKind.Absolute,out var u)&&(u.Scheme=="https"||u.Scheme=="http"))return u.AbsoluteUri;if(!s.Contains(' ')&&s.Contains('.')&&Uri.TryCreate("https://"+s,UriKind.Absolute,out u))return u.AbsoluteUri;return "https://duckduckgo.com/?q="+Uri.EscapeDataString(s);}
 void Navigate(){var view=Active;if(view?.CoreWebView2==null)return;var target=Normalize(address.Text);if(target==Home)GoHome(view);else view.CoreWebView2.Navigate(target);view.Focus();}
 void GoHome(WebView2? view){if(view?.CoreWebView2==null)return;view.CoreWebView2.NavigateToString(HomeHtml);if(Active==view)address.Text="";}
 async void Open(string url,bool focus){try{await AddTab(url,focus);}catch(OperationCanceledException){}catch(Exception e){MessageBox.Show("Unable to initialize browser: "+e.Message);}}
 async Task<WebView2> AddTab(string? url,bool focus){
  var p=new TabPage("New tab"){BackColor=Background,Padding=new Padding(0)};var w=new WebView2(){Dock=DockStyle.Fill,DefaultBackgroundColor=Background};p.Controls.Add(w);var old=tabs.SelectedTab;tabs.TabPages.Add(p);if(focus||old==null){tabs.SelectedTab=p;RefreshActive();}else{tabs.SelectedTab=old;tabs.Invalidate();}
  try{
   environment??=CoreWebView2Environment.CreateAsync(null,Path.Combine(folder,"WebData"));
   var env=await environment;if(p.IsDisposed||w.IsDisposed)throw new OperationCanceledException("Tab closed");
   await w.EnsureCoreWebView2Async(env);
   if(p.IsDisposed||w.IsDisposed)throw new OperationCanceledException("Tab closed");
   w.CoreWebView2.Settings.AreHostObjectsAllowed=false;w.CoreWebView2.Settings.IsWebMessageEnabled=false;
   w.CoreWebView2.PermissionRequested+=(_,e)=>e.State=CoreWebView2PermissionState.Deny;
   w.CoreWebView2.SourceChanged+=(_,_)=>{if(tabs.SelectedTab==p){var source=w.Source?.ToString();address.Text=source=="about:blank"?"":source??"";UpdateNavigation();}};
   w.CoreWebView2.HistoryChanged+=(_,_)=>{if(tabs.SelectedTab==p)UpdateNavigation();};
   w.CoreWebView2.DocumentTitleChanged+=(_,_)=>{p.Text=string.IsNullOrWhiteSpace(w.CoreWebView2.DocumentTitle)||w.Source?.ToString()=="about:blank"?"New tab":w.CoreWebView2.DocumentTitle;tabs.Invalidate();};
   w.CoreWebView2.NewWindowRequested+=async (_,e)=>{var def=e.GetDeferral();try{if(!e.IsUserInitiated){e.Handled=true;return;}var child=await AddTab(null,!background&&tabs.SelectedTab==p);e.NewWindow=child.CoreWebView2;}catch{e.Handled=true;}finally{def.Complete();}};
   if(url==Home)GoHome(w);else if(url!=null)w.CoreWebView2.Navigate(url);return w;
  }catch{if(!p.IsDisposed){if(bar.Parent==p)bar.Parent=null;tabs.TabPages.Remove(p);p.Dispose();RefreshActive();}throw;}
 }

 // Local, script-free start page; no third-party assets or requests until the user navigates.
 const string HomeHtml="""
 <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>New tab</title>
 <style>
 :root{color-scheme:dark;--bg:#151921;--panel:#252b36;--ink:#e0e7ef;--muted:#aab6c8}
 *{box-sizing:border-box}body{font:15px "Segoe UI",sans-serif;margin:0;background:var(--bg);color:var(--ink)}
 main{width:min(100% - 32px,520px);margin:clamp(28px,10vh,84px) auto;text-align:center}
 svg{width:78px;height:78px;display:block;margin:auto}h1{font-size:30px;letter-spacing:-.5px;margin:12px 0 2px;font-weight:600}p{margin:0;color:var(--muted)}
 form{display:flex;margin:28px 0 0;border:1px solid #3b4656;border-radius:26px;background:var(--panel);min-height:52px;align-items:center;padding:0 6px 0 16px;gap:12px}form:focus-within{border-color:#13dccb}
 input{font:inherit;color:var(--ink);border:0;outline:0;background:transparent;flex:1;min-width:0}input::placeholder{color:var(--muted)}button{background:none;color:inherit;font-size:25px;border:0;border-radius:21px;width:42px;height:42px;cursor:pointer}button:hover,button:focus-visible{background:#3b4656}
 h2{text-align:left;font-size:11px;letter-spacing:.1em;color:var(--muted);margin:29px 0 12px}nav{display:grid;grid-template-columns:repeat(3,1fr);gap:10px}a{color:var(--muted);font-size:12px;text-decoration:none;padding:12px;border-radius:16px}a:hover,a:focus-visible{background:var(--panel)}.tile{display:grid;place-items:center;width:52px;height:52px;border-radius:16px;background:var(--panel);font-size:22px;font-weight:650;color:var(--ink);margin:0 auto 9px}.google{color:#76a9fa}.youtube{color:#f56868}
 </style></head><body><main>
 <svg viewBox="0 0 108 108" aria-hidden="true"><path fill="#13DCCB" d="M54 8L94 31L74 43L54 31L34 43L14 31Z"/><path fill="#087DEB" d="M14 31L34 43V65L54 77V100L14 77Z"/><path fill="#7650E9" d="M94 31V77L54 100V77L74 65V43Z"/></svg>
 <h1>AZ Browser</h1><p>Your web. Your rules.</p>
 <form method="get" action="https://duckduckgo.com/"><span aria-hidden="true">⌕</span><input name="q" placeholder="Search the web" aria-label="Search the web" required><button aria-label="Search" type="submit">→</button></form>
 <h2>SHORTCUTS</h2><nav><a href="https://google.com"><span class="tile google">G</span>Google</a><a href="https://youtube.com"><span class="tile youtube">▶</span>YouTube</a><a href="https://github.com"><span class="tile">GH</span>GitHub</a></nav>
 </main></body></html>
 """;
}
