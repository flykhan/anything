package dev.fastsearch.android;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SafeBrowsingResponse;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebHistoryItem;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Ordinary network browsing only; distinct from the local-file preview and app update flow. */
public final class BrowserActivity extends Activity {
    static final String TITLE="Browser and downloads";
    private UiTheme theme;
    private LinearLayout root, rows, directRows;
    private BrowserDirectDownload direct;
    private final Runnable directPoll=this::pollDirect;
    private BrowserHlsJob hlsJob;
    private String refreshDownloadId;
    private BrowserHlsJob.Request hlsInspection;
    private AppSheet hlsSheet;
    private LinearLayout hlsRows;
    private TextView hlsStatus;
    private ProgressBar hlsProgress;
    private final Runnable hlsPoll=this::pollHls;
    private FrameLayout body,viewport;
    private BrowserFullscreenGesture<PageContext> fullscreenGesture;
    private FullscreenSession fullscreen;
    private FullscreenConsent fullscreenConsent;
    private LinearLayout fullscreenAssistHint;
    private TextView fullscreenAssistMessage;
    private final BrowserFullscreenAssistance<PageContext> fullscreenAssist=new BrowserFullscreenAssistance<>();
    private final Runnable fullscreenArmTimeout=this::clearFullscreenArm;
    private final Set<WebChromeClient.CustomViewCallback> finishedFullscreenCallbacks=
            Collections.newSetFromMap(new WeakHashMap<>());
    private ScrollView queue;
    static final int MAX_TABS=8;
    static final int ADDRESS_CHROME_DP=52,REVEAL_CHROME_DP=48;
    private BrowserScrollChrome scrollChrome;
    private Button revealChrome;
    private AccessibilityManager accessibility;
    private AccessibilityManager.TouchExplorationStateChangeListener chromeAccessibility;
    private boolean controlsHidden, keepControlsVisible;
    private static final class BrowserTab {
        volatile WebView view;
        URI site, pendingLink, submittedGoogleSearch;
        long navigationGeneration;
        volatile URI navigationOrigin;
        final BrowserMediaEvidence mediaEvidence=new BrowserMediaEvidence(uri->BrowserRules.https(uri.toASCIIString())!=null);
        final Semaphore mediaInspectionSlots=new Semaphore(32);
        volatile long mediaGeneration;
        String mediaToken;
        boolean mediaNavigationPrepared;
        volatile boolean mediaCaptureEnabled;
        String loadedAddress="",draft,notice="";
        String mobileAgent,desktopAgent;
        boolean desktop, mobileWide, mobileOverview;
        boolean handoffBlocked;
    }
    private final List<BrowserTab> sessions=new ArrayList<>();
    private final BrowserClosedTabs closedTabs=new BrowserClosedTabs();
    private BrowserTab active;
    private WebView web; // Mirrors only the active tab; downloads never get a separate WebView.
    private TextView notice;
    private LinearLayout addressChrome;
    private Button capturedMedia;
    private EditText address;
    private boolean updatingAddress;
    private AppSheet tabPicker, pagePicker, bookmarkPicker, linkPicker, mediaPicker, historyPicker;
    private long chromeGeneration;
    private static final String BOOKMARKS_PREF="browser-bookmarks";
    private ProgressBar progress;
    private AppSheet approval;
    private boolean showingQueue, foreground, queryRunning;
    private OnBackInvokedCallback browserBack;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService mediaWorker=Executors.newSingleThreadExecutor();
    private final ExecutorService mediaProbeWorker=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),new ThreadPoolExecutor.DiscardPolicy());
    private final Runnable poll=this::refreshDownloads;
    private LinearLayout findBar;
    private EditText findText;
    private TextView matchStatus;
    private ImageButton findPrevious,findNext;
    private PageContext findPage;
    private long findGeneration;
    private final Runnable findSoon=this::searchPage;

    @Override public void onCreate(Bundle state){
        theme=UiTheme.apply(this);
        super.onCreate(state);
        theme.bars(this);
        root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.surface);
        root.setFocusableInTouchMode(true);
        viewport=new FrameLayout(this);
        viewport.setBackgroundColor(theme.surface);
        viewport.setOnApplyWindowInsetsListener((view,insets)->{
            int left=insets.getSystemWindowInsetLeft(),top=insets.getSystemWindowInsetTop();
            int right=insets.getSystemWindowInsetRight(),bottom=insets.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null){
                android.view.DisplayCutout cutout=insets.getDisplayCutout();
                left=Math.max(left,cutout.getSafeInsetLeft());top=Math.max(top,cutout.getSafeInsetTop());
                right=Math.max(right,cutout.getSafeInsetRight());bottom=Math.max(bottom,cutout.getSafeInsetBottom());
            }
            view.setPadding(left,top,right,bottom);
            return insets.consumeSystemWindowInsets();
        });
        addressChrome=new LinearLayout(this);
        addressChrome.setPaddingRelative(dp(6),dp(2),dp(6),dp(2));
        addressChrome.setGravity(Gravity.CENTER_VERTICAL);
        addressChrome.setBackgroundColor(theme.chrome);
        scrollChrome=new BrowserScrollChrome(dp(10),dp(60),dp(36),dp(12));
        fullscreenGesture=new BrowserFullscreenGesture<>(dp(14));
        address=new EditText(this);
        address.setOnFocusChangeListener((v,focused)->{if(focused)showControls();});
        address.setSingleLine();address.setTextSize(15);
        address.setTypeface(getResources().getFont(R.font.inter));
        address.setTextColor(theme.ink);address.setHintTextColor(theme.muted);
        address.setHint(I18n.t("Search Google or enter a URL"));
        address.setSelectAllOnFocus(true);
        address.setSaveEnabled(false);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if(Build.VERSION.SDK_INT>=30)address.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        address.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence old,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence value,int start,int before,int count){
                if(!updatingAddress&&active!=null&&address.hasFocus()){
                    String typed=value.toString();
                    active.draft=typed.equals(tabAddress(active))?null:typed;
                }
            }
            @Override public void afterTextChanged(Editable value){}
        });
        address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        address.setBackground(theme.searchFieldBackground(dp(24),dp(1)));
        address.setPadding(dp(12),0,dp(12),0);
        address.setOnEditorActionListener((field,id,event)->{
            if(event!=null&&(event.getKeyCode()==KeyEvent.KEYCODE_ENTER
                    ||event.getKeyCode()==KeyEvent.KEYCODE_NUMPAD_ENTER)){
                if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled())openAddress();
                return true;
            }
            if(id!=EditorInfo.IME_ACTION_GO)return false;
            openAddress();return true;
        });
        LinearLayout.LayoutParams addressParams=new LinearLayout.LayoutParams(0,dp(48),1);
        addressParams.setMarginStart(dp(4));addressParams.setMarginEnd(dp(5));
        addressChrome.addView(address,addressParams);
        capturedMedia=button("",v->{
            PageContext page=currentPage();
            if(page!=null&&!chromeSheetShowing())inspectMedia(page);
        });
        capturedMedia.setVisibility(View.GONE);
        addressChrome.addView(capturedMedia,new LinearLayout.LayoutParams(-2,dp(48)));
        addressChrome.addView(iconButton("Page actions",R.drawable.ic_more,false,v->showPageActions()),
                new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(addressChrome,new LinearLayout.LayoutParams(-1,dp(ADDRESS_CHROME_DP)));
        revealChrome=button("",v->{
            showControls();
            if(!root.isInTouchMode())address.requestFocus();
        });
        revealChrome.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        revealChrome.setPaddingRelative(dp(16),0,dp(16),0);
        revealChrome.setTooltipText(I18n.t("Show browser controls"));
        android.graphics.drawable.Drawable revealIcon=getDrawable(R.drawable.ic_options).mutate();
        revealIcon.setTint(theme.muted);
        revealIcon.setBounds(0,0,dp(20),dp(20));
        revealChrome.setCompoundDrawablesRelative(null,null,revealIcon,null);
        revealChrome.setCompoundDrawablePadding(dp(12));
        revealChrome.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.line),
                AppSheet.shape(theme.chrome,0),null));
        revealChrome.setVisibility(View.GONE);
        root.addView(revealChrome,new LinearLayout.LayoutParams(-1,dp(REVEAL_CHROME_DP)));
        accessibility=getSystemService(AccessibilityManager.class);
        chromeAccessibility=on->{if(on)root.post(this::showControls);};
        if(accessibility!=null)accessibility.addTouchExplorationStateChangeListener(chromeAccessibility);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(theme.accent));
        progress.setVisibility(View.GONE);
        root.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));
        notice=label("",theme.muted,13);notice.setVisibility(View.GONE);
        notice.setPadding(dp(16),dp(9),dp(16),dp(9));
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(notice);
        createFullscreenAssistHint();
        createFindBar();
        body=new FrameLayout(this);
        root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        queue=new ScrollView(this);
        rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(16),dp(14),dp(16),dp(14));
        queue.addView(rows,new ScrollView.LayoutParams(-1,-2));
        queue.setFillViewport(true);queue.setVisibility(View.GONE);
        body.addView(queue,new FrameLayout.LayoutParams(-1,-1));
        viewport.addView(root,new FrameLayout.LayoutParams(-1,-1));
        setContentView(viewport);
        root.requestFocus();
        active=new BrowserTab();sessions.add(active);
        createWebView();
        if(state!=null){
            if(state.getBoolean("queue"))setQueue(true);
            // Do not silently reload a potentially sensitive URL or resubmit a form after recreation.
            if(state.getBoolean("hadPage"))tabMessage(active,"Enter a URL or search to continue.");
        }
    }

    @SuppressWarnings("deprecation")
    private void createWebView(){
        BrowserTab tab=active;
        try{
            web=new WebView(this){
                @Override public boolean onTouchEvent(MotionEvent event){
                    fullscreenTouch(tab,this,event);
                    pageTouch(tab,this,event);
                    return super.onTouchEvent(event); // No native WebView click or accessibility action is consumed.
                }
                @Override public boolean onKeyUp(int code,KeyEvent event){
                    fullscreenKey(tab,this,code,event);
                    return super.onKeyUp(code,event);
                }
            };
            tab.view=web;
            WebView browserView=web;
            web.setBackgroundColor(theme.surface);
            WebSettings settings=web.getSettings();
            tab.mobileAgent=settings.getUserAgentString();
            tab.desktopAgent=BrowserDesktopSite.userAgent(tab.mobileAgent);
            tab.mobileWide=settings.getUseWideViewPort();tab.mobileOverview=settings.getLoadWithOverviewMode();
            if(tab.desktop&&tab.desktopAgent!=null)applySiteMode(tab,settings,true);
            else tab.desktop=false;
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setAllowFileAccessFromFileURLs(false);
            settings.setAllowUniversalAccessFromFileURLs(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            settings.setSupportMultipleWindows(false);
            settings.setSupportZoom(true);
            // Use the system WebView's pinch behavior, not floating legacy zoom buttons.
            settings.setBuiltInZoomControls(true);
            settings.setDisplayZoomControls(false);
            settings.setGeolocationEnabled(false);
            settings.setMediaPlaybackRequiresUserGesture(true);
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            if(Build.VERSION.SDK_INT>=26)settings.setSafeBrowsingEnabled(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
            web.setWebViewClient(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
                    ? new SafeBrowsingClient(tab) : new BrowserClient(tab));
            installMediaCapture(tab,browserView);
            web.setWebChromeClient(new WebChromeClient(){
                @Override public void onShowCustomView(View custom,CustomViewCallback callback){
                    showWebFullscreen(tab,browserView,custom,callback);
                }
                @Override public void onHideCustomView(){
                    if(fullscreen!=null&&fullscreen.page.tab==tab&&fullscreen.page.view==browserView
                            ||fullscreenConsent!=null&&fullscreenConsent.page.tab==tab&&fullscreenConsent.page.view==browserView)
                        leaveWebFullscreen(false,true);
                }
                @Override public void onProgressChanged(WebView v,int percent){
                    if(!isActive(tab,v))return;
                    progress.setProgress(percent);
                    progress.setVisibility(!showingQueue&&percent<100?View.VISIBLE:View.GONE);
                    if(percent<100)showControls();
                }
                @Override public void onPermissionRequest(PermissionRequest request){request.deny();}
                @Override public void onGeolocationPermissionsShowPrompt(String origin,GeolocationPermissions.Callback callback){
                    callback.invoke(origin,false,false);
                }
                @Override public boolean onShowFileChooser(WebView view,android.webkit.ValueCallback<Uri[]> reply,FileChooserParams p){
                    reply.onReceiveValue(null);return true;
                }
            });
            web.setOnLongClickListener(v->onPageLongPress(tab,browserView));
            web.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
                if(isActive(tab,browserView))scrollChrome.scrolled(oldY,y);
            });
            web.setDownloadListener((url,agent,disposition,mime,length)->{
                if(isActive(tab,browserView)&&!showingQueue)offer(url,disposition,mime,length);
            });
            web.setVisibility(showingQueue?View.GONE:View.VISIBLE);
            body.addView(web,0,new FrameLayout.LayoutParams(-1,-1));
        }catch(RuntimeException unavailable){
            destroyWeb(tab);tabMessage(tab,"Android System WebView is unavailable. Update or enable it to browse.");
        }
    }

    private static URI allowedRequest(WebResourceRequest request,URI origin){
        return BrowserRules.browsingRequest(request.getUrl().toString(),request.isForMainFrame(),origin);
    }

    private void installMediaCapture(BrowserTab tab,WebView view){
        if(!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                ||!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))return;
        // The bridge only accepts observations, with public HTTPS and observed-request checks.
        Set<String> origins=Collections.singleton("*");
        try(InputStream input=getAssets().open("browser-media-capture.js")){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] chunk=new byte[4096];
            for(int count;(count=input.read(chunk))!=-1;)bytes.write(chunk,0,count);
            WebViewCompat.addWebMessageListener(view,"AnythingMediaCapture",origins,
                    (sender,message,origin,isMainFrame,frame)->{
                        if(isDestroyed()||tab.view!=sender||tab.mediaToken==null||origin==null
                                ||message.getType()!=WebMessageCompat.TYPE_STRING
                                ||BrowserRules.browsingHttps(origin.toString())==null)return;
                        String raw=message.getData();
                        if("ready".equals(raw)){frame.postMessage(tab.mediaToken);return;}
                        if(raw==null||raw.length()>BrowserMediaEvidence.MAX_BODY_BYTES*2
                                ||!tab.mediaInspectionSlots.tryAcquire())return;
                        long generation=tab.mediaGeneration;
                        String token=tab.mediaToken;
                        URI sourceOrigin=URI.create(origin.toString());
                        mediaWorker.execute(()->{
                            try{
                                JSONObject record=new JSONObject(raw);
                                if(!token.equals(record.optString("documentToken")))return;
                                if(record.optBoolean("playing",false)){
                                    tab.mediaEvidence.setActiveFrame(generation,frame,sourceOrigin);
                                    URI directUrl=BrowserDownloadProtocol.capturedAddress(
                                            BrowserRules.https(record.optString("directUrl")));
                                    if(directUrl!=null)tab.mediaEvidence.observeDirectPlayback(generation,frame,
                                            directUrl,record.optInt("videoHeight"),record.optInt("seconds"));
                                }else if(record.has("playlistHint")){
                                    URI hint=BrowserRules.https(record.optString("playlistHint"));
                                    if(BrowserHlsPlan.capturedAddress(hint)!=null)
                                        main.postDelayed(()->probeObservedPlaylist(tab,sender,generation,frame,sourceOrigin,hint),400);
                                    return;
                                }else{
                                    URI request=BrowserRules.https(record.optString("requestUrl"));
                                    URI response=BrowserRules.https(record.optString("responseUrl"));
                                    if(response==null||!response.equals(request))return;
                                    if(!tab.mediaEvidence.observeResponse(generation,frame,request,response,
                                            record.optInt("status"),record.optString("mime"),
                                            record.isNull("text")?null:record.optString("text")))return;
                                }
                                main.post(()->{
                                    if(tab.view==sender&&tab.mediaGeneration==generation&&active==tab)
                                        refreshCapturedMedia();
                                });
                            }catch(org.json.JSONException malformed){
                                // Page messages are untrusted.
                            }finally{tab.mediaInspectionSlots.release();}
                        });
                    });
            WebViewCompat.addDocumentStartJavaScript(view,new String(bytes.toByteArray(),StandardCharsets.UTF_8),origins);
            tab.mediaCaptureEnabled=true;
        }catch(IOException|RuntimeException unavailable){
            WebViewCompat.removeWebMessageListener(view,"AnythingMediaCapture");
        }
    }

    private void probeObservedPlaylist(BrowserTab tab,WebView view,long generation,Object frame,URI origin,URI address){
        if(tab.view!=view||tab.mediaGeneration!=generation||isDestroyed()
                ||!tab.mediaEvidence.beginPlaylistProbe(generation,frame,address))return;
        BrowserDownloadProtocol.PlaybackContext context=new BrowserDownloadProtocol.PlaybackContext(origin,
                view.getSettings().getUserAgentString());
        mediaProbeWorker.execute(()->{
            try{
                BrowserDownloadProtocol.Gate gate=()->{
                    if(Thread.currentThread().isInterrupted()||!tab.mediaEvidence.isActiveFrame(generation,frame))
                        throw new java.io.InterruptedIOException();
                };
                BrowserHlsTransfer.PlaylistBody result=BrowserHlsTransfer.probePlaylist(address,
                        BrowserHlsTransfer.publicClient(socket->{},context),gate);
                String text=new String(result.bytes,StandardCharsets.UTF_8);
                if(tab.mediaEvidence.observeResponse(generation,frame,address,result.address,200,"application/vnd.apple.mpegurl",text)){
                    main.post(()->{
                        if(tab.view==view&&tab.mediaGeneration==generation&&active==tab)refreshCapturedMedia();
                    });
                }
            }catch(IOException|RuntimeException unavailable){
                // A public probe is optional when WebView cannot expose the response.
            }
        });
    }

    private void resetMediaCapture(BrowserTab tab){
        tab.mediaGeneration=tab.mediaEvidence.beginNavigation();
        tab.mediaToken=UUID.randomUUID().toString();
        if(active==tab)refreshCapturedMedia();
    }

    private void refreshCapturedMedia(){
        if(capturedMedia==null)return;
        int count=active==null||active.site==null||showingQueue?0:
                active.mediaEvidence.rows(active.mediaGeneration).size();
        capturedMedia.setVisibility(count==0?View.GONE:View.VISIBLE);
        if(count==0)return;
        capturedMedia.setText(String.valueOf(count));
        capturedMedia.setContentDescription(getResources().getQuantityString(R.plurals.browser_captured_media,count,count));
    }

    private boolean isActive(BrowserTab tab,WebView view){
        return active==tab&&web==view&&tab.view==view;
    }

    private boolean allowWebFullscreen(PageContext page){
        return fullscreen==null&&hasWindowFocus()&&!chromeSheetShowing()&&findPage==null&&!address.hasFocus()
                &&reviewablePage(page);
    }

    private void fullscreenTouch(BrowserTab tab,WebView view,MotionEvent event){
        if(!isActive(tab,view))return;
        InputDevice device=event.getDevice();
        int obscured=MotionEvent.FLAG_WINDOW_IS_OBSCURED;
        if(Build.VERSION.SDK_INT>=29)obscured|=MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
        if(device==null||device.isVirtual()||device.getId()<=0||event.getPointerCount()!=1
                ||(event.getFlags()&obscured)!=0
                ||!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)&&!event.isFromSource(InputDevice.SOURCE_STYLUS)){
            fullscreenGesture.cancel();return;
        }
        int tool=event.getToolType(0);
        if(tool!=MotionEvent.TOOL_TYPE_FINGER&&tool!=MotionEvent.TOOL_TYPE_STYLUS){
            fullscreenGesture.cancel();return;
        }
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                PageContext page=currentPage();
                fullscreenGesture.down(allowWebFullscreen(page)?page:null,device.getId(),
                        event.getX(),event.getY(),event.getEventTime());
                break;
            case MotionEvent.ACTION_MOVE:fullscreenGesture.move(device.getId(),event.getX(),event.getY());break;
            case MotionEvent.ACTION_UP:fullscreenGesture.up(device.getId(),event.getX(),event.getY(),event.getEventTime());break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:fullscreenGesture.cancel();break;
            default:break;
        }
    }

    private void fullscreenKey(BrowserTab tab,WebView view,int code,KeyEvent event){
        if(!isActive(tab,view))return;
        fullscreenGesture.cancel();
        InputDevice device=event.getDevice();
        if(device==null||device.isVirtual()||device.getId()<=0||event.isCanceled()||event.getRepeatCount()!=0
                ||!event.hasNoModifiers()||!event.isFromSource(InputDevice.SOURCE_KEYBOARD)
                ||(code!=KeyEvent.KEYCODE_ENTER&&code!=KeyEvent.KEYCODE_NUMPAD_ENTER&&code!=KeyEvent.KEYCODE_SPACE
                   &&code!=KeyEvent.KEYCODE_DPAD_CENTER))return;
        PageContext page=currentPage();
        if(allowWebFullscreen(page))fullscreenGesture.key(page,event.getEventTime());
    }

    private final class FullscreenSession {
        final PageContext page;
        final View custom, previousFocus=getCurrentFocus();
        final int accessibility=root.getImportantForAccessibility(),focusability=root.getDescendantFocusability();
        final int scrollX,scrollY;
        final boolean ownedStatusFlag=(getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_FULLSCREEN)==0;
        final WebChromeClient.CustomViewCallback callback;
        final LinearLayout overlay=new LinearLayout(BrowserActivity.this);
        final FrameLayout media=new FrameLayout(BrowserActivity.this);
        FullscreenSession(PageContext page,View custom,WebChromeClient.CustomViewCallback callback){
            this.page=page;this.custom=custom;this.callback=callback;
            scrollX=page.view.getScrollX();scrollY=page.view.getScrollY();
        }
    }

    private void showWebFullscreen(BrowserTab tab,WebView view,View custom,WebChromeClient.CustomViewCallback callback){
        if(callback==null||finishedFullscreenCallbacks.contains(callback)
                ||fullscreen!=null&&fullscreen.callback==callback
                ||fullscreenConsent!=null&&fullscreenConsent.callback==callback)return;
        if(!isActive(tab,view)||custom==null||custom.getParent()!=null){finishCustomCallback(callback,true);return;}
        long now=SystemClock.uptimeMillis();
        PageContext physical=fullscreenGesture.take(now);
        if(allowWebFullscreen(physical)&&physical.tab==tab&&physical.view==view){
            clearFullscreenArm();
            attachWebFullscreen(physical,custom,callback);
            return;
        }
        PageContext assisted=fullscreenAssist.take(now);
        clearFullscreenArm();
        if(!allowWebFullscreen(assisted)||assisted.tab!=tab||assisted.view!=view){
            finishCustomCallback(callback,true);return;
        }
        // An explicit app gesture authorizes this one review, not entry. A webpage cannot arm it.
        reviewFullscreenRequest(assisted,custom,callback);
    }

    private void attachWebFullscreen(PageContext page,View custom,WebChromeClient.CustomViewCallback callback){
        FullscreenSession opening=new FullscreenSession(page,custom,callback);
        fullscreen=opening;
        try{
            opening.overlay.setOrientation(LinearLayout.VERTICAL);
            opening.overlay.setBackgroundColor(Color.BLACK);
            opening.overlay.setClickable(true);
            opening.overlay.setFocusableInTouchMode(true);
            LinearLayout header=new LinearLayout(this);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setBackgroundColor(theme.chrome);
            header.setPaddingRelative(dp(12),0,dp(4),0);
            TextView origin=label(fullscreenOrigin(page),theme.ink,13);
            origin.setSingleLine();origin.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            header.addView(origin,new LinearLayout.LayoutParams(0,-2,1));
            Button exit=button(getString(R.string.browser_fullscreen_exit),v->leaveWebFullscreen(true,true));
            exit.setMinimumWidth(dp(48));exit.setGravity(Gravity.CENTER);exit.setFocusableInTouchMode(true);
            header.addView(exit,new LinearLayout.LayoutParams(-2,dp(48)));
            opening.overlay.addView(header,new LinearLayout.LayoutParams(-1,dp(48)));
            opening.media.setBackgroundColor(Color.BLACK);
            opening.media.addView(custom,new FrameLayout.LayoutParams(-1,-1));
            opening.overlay.addView(opening.media,new LinearLayout.LayoutParams(-1,0,1));
            root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            viewport.addView(opening.overlay,new FrameLayout.LayoutParams(-1,-1));
            if(opening.ownedStatusFlag)getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            // Keep the system navigation bar and native origin/exit strip available at all times.
            exit.requestFocus();
            refreshBrowserBack();
        }catch(RuntimeException unavailable){leaveWebFullscreen(true,true);}
    }

    private String fullscreenOrigin(PageContext page){
        String host=page.page.getHost()+(page.page.getPort()>0&&page.page.getPort()!=443?":"+page.page.getPort():"");
        return getString(R.string.browser_fullscreen_origin,host);
    }

    private void createFullscreenAssistHint(){
        fullscreenAssistHint=new LinearLayout(this);
        fullscreenAssistHint.setBackgroundColor(theme.chrome);
        fullscreenAssistHint.setGravity(Gravity.CENTER_VERTICAL);
        fullscreenAssistHint.setPaddingRelative(dp(12),0,dp(4),0);
        TextView help=fullscreenAssistMessage=label("",theme.ink,13);
        help.setPaddingRelative(0,dp(6),dp(4),dp(6));
        help.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        fullscreenAssistHint.addView(help,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton cancel=iconButton(getString(R.string.browser_fullscreen_assist_cancel),R.drawable.ic_close,false,
                v->clearFullscreenArm());
        fullscreenAssistHint.addView(cancel,new LinearLayout.LayoutParams(dp(48),dp(48)));
        fullscreenAssistHint.setVisibility(View.GONE);
        root.addView(fullscreenAssistHint,new LinearLayout.LayoutParams(-1,-2));
    }

    private void armFullscreenAssistance(PageContext page){
        if(!reviewablePage(page)||fullscreen!=null||fullscreenConsent!=null)return;
        closeFind();leaveAddress();showControls();
        clearFullscreenArm();
        fullscreenGesture.cancel();
        fullscreenAssist.arm(page,SystemClock.uptimeMillis());
        fullscreenAssistHint.setVisibility(View.VISIBLE);
        fullscreenAssistMessage.setText(R.string.browser_fullscreen_assist_hint);
        main.postDelayed(fullscreenArmTimeout,BrowserFullscreenAssistance.ARM_MILLIS);
        refreshBrowserBack();
    }

    private void clearFullscreenArm(){
        fullscreenAssist.clear();
        main.removeCallbacks(fullscreenArmTimeout);
        if(fullscreenAssistHint!=null&&fullscreenAssistHint.getVisibility()==View.VISIBLE){
            fullscreenAssistHint.setVisibility(View.GONE);
            fullscreenAssistMessage.setText("");
            refreshBrowserBack();
        }
    }

    private final class FullscreenConsent {
        final PageContext page;
        final View custom;
        final WebChromeClient.CustomViewCallback callback;
        final long started=SystemClock.uptimeMillis();
        final AppSheet sheet=new AppSheet(BrowserActivity.this,getString(R.string.browser_fullscreen_review_title));
        final Runnable timeout=()->{if(fullscreenConsent==this)clearFullscreenConsent(true);};
        boolean accepted;
        FullscreenConsent(PageContext page,View custom,WebChromeClient.CustomViewCallback callback){
            this.page=page;this.custom=custom;this.callback=callback;
        }
    }

    private void reviewFullscreenRequest(PageContext page,View custom,WebChromeClient.CustomViewCallback callback){
        FullscreenConsent request=new FullscreenConsent(page,custom,callback);
        fullscreenConsent=request;
        request.sheet.content.addView(request.sheet.text(fullscreenOrigin(page),15,theme.ink));
        request.sheet.content.addView(request.sheet.text(getString(R.string.browser_fullscreen_review_text),14,theme.muted));
        request.sheet.action(I18n.t("Cancel"),false,false,null);
        Button allow=request.sheet.action(getString(R.string.browser_fullscreen_review_allow),true,false,null);
        allow.setOnClickListener(v->{
            if(fullscreenConsent!=request||request.accepted)return;
            request.accepted=true;
            request.sheet.dismiss();
            main.post(()->completeFullscreenConsent(request));
        });
        request.sheet.setOnDismissListener(d->{
            if(fullscreenConsent==request&&!request.accepted)clearFullscreenConsent(true);
        });
        main.postDelayed(request.timeout,BrowserFullscreenAssistance.REVIEW_MILLIS);
        try{request.sheet.show();refreshBrowserBack();}
        catch(RuntimeException unavailable){clearFullscreenConsent(true);}
    }

    private void completeFullscreenConsent(FullscreenConsent request){
        if(fullscreenConsent!=request||!request.accepted)return;
        if(SystemClock.uptimeMillis()-request.started>=BrowserFullscreenAssistance.REVIEW_MILLIS
                ||!reviewablePage(request.page)||request.custom.getParent()!=null
                ||finishedFullscreenCallbacks.contains(request.callback)){
            clearFullscreenConsent(true);return;
        }
        // Dismissing the native Dialog is asynchronous. Wait for the Activity's own window.
        if(!hasWindowFocus())return;
        fullscreenConsent=null;
        main.removeCallbacks(request.timeout);
        if(!allowWebFullscreen(request.page)){
            finishCustomCallback(request.callback,true);refreshBrowserBack();return;
        }
        attachWebFullscreen(request.page,request.custom,request.callback);
    }

    private void clearFullscreenConsent(boolean requestExit){
        FullscreenConsent old=fullscreenConsent;
        if(old==null)return;
        fullscreenConsent=null;
        main.removeCallbacks(old.timeout);
        if(old.sheet.isShowing())old.sheet.dismiss();
        finishCustomCallback(old.callback,requestExit);
        refreshBrowserBack();
    }

    private void finishCustomCallback(WebChromeClient.CustomViewCallback callback,boolean requestExit){
        if(!finishedFullscreenCallbacks.add(callback)||!requestExit)return;
        try{callback.onCustomViewHidden();}
        catch(RuntimeException rendererGone){/* Chrome may already have lost the renderer. */}
    }

    private void leaveWebFullscreen(boolean requestExit,boolean restore){
        if(fullscreenGesture!=null)fullscreenGesture.cancel();
        clearFullscreenArm();
        clearFullscreenConsent(requestExit);
        FullscreenSession closing=fullscreen;
        if(closing==null)return;
        fullscreen=null; // Clear ownership before Chromium can synchronously call onHideCustomView.
        if(closing.custom.getParent()==closing.media)closing.media.removeView(closing.custom);
        if(closing.overlay.getParent()==viewport)viewport.removeView(closing.overlay);
        root.setImportantForAccessibility(closing.accessibility);
        root.setDescendantFocusability(closing.focusability);
        if(closing.ownedStatusFlag)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        finishCustomCallback(closing.callback,requestExit);
        refreshBrowserBack();
        if(restore&&closing.page.stillCurrent()){
            if(closing.previousFocus!=null&&closing.previousFocus.isShown())closing.previousFocus.requestFocus();
            else closing.page.view.requestFocus();
            closing.page.view.postOnAnimation(()->{
                if(fullscreen==null&&closing.page.stillCurrent())
                    closing.page.view.scrollTo(closing.scrollX,closing.scrollY);
            });
        }
    }

    private void pageTouch(BrowserTab tab,WebView view,MotionEvent event){
        if(!isActive(tab,view))return;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(autoChromeAllowed())scrollChrome.begin(event.getX(),event.getY());
                else scrollChrome.cancel();
                break;
            case MotionEvent.ACTION_MOVE:
                if(event.getPointerCount()==1)scrollChrome.move(event.getX(),event.getY());
                else scrollChrome.cancel();
                break;
            case MotionEvent.ACTION_UP:
                BrowserScrollChrome.Change change=scrollChrome.finish(controlsHidden,view.getScrollY());
                if(change!=BrowserScrollChrome.Change.NONE){
                    long navigation=tab.navigationGeneration;
                    view.postOnAnimation(()->{
                        if(isActive(tab,view)&&tab.navigationGeneration==navigation&&autoChromeAllowed()){
                            if(change==BrowserScrollChrome.Change.HIDE)hideControls();
                            else showControls();
                        }
                    });
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL: scrollChrome.cancel();break;
        }
    }

    private boolean autoChromeAllowed(){
        return fullscreen==null&&!fullscreenAssistShown()&&foreground&&!keepControlsVisible&&!showingQueue&&!addressChrome.hasFocus()
                &&(accessibility==null||!accessibility.isTouchExplorationEnabled())
                &&findPage==null&&!chromeSheetShowing()&&active!=null&&active.site!=null&&web!=null
                &&progress.getVisibility()!=View.VISIBLE&&notice.getVisibility()!=View.VISIBLE;
    }

    private boolean fullscreenAssistShown(){
        return fullscreenAssistHint!=null&&fullscreenAssistHint.getVisibility()==View.VISIBLE;
    }

    private void hideControls(){
        if(controlsHidden||!autoChromeAllowed())return;
        URI site=active.site;
        String host=site.getHost()+(site.getPort()>0&&site.getPort()!=443?":"+site.getPort():"");
        if(host.isEmpty())return;
        controlsHidden=true;
        revealChrome.setText(getString(R.string.browser_reveal_controls,host));
        revealChrome.setContentDescription(getString(R.string.browser_reveal_controls_accessibility,host));
        addressChrome.setVisibility(View.GONE);
        revealChrome.setVisibility(View.VISIBLE);
    }

    private void showControls(){
        if(scrollChrome!=null)scrollChrome.cancel();
        if(!controlsHidden)return;
        controlsHidden=false;
        revealChrome.setVisibility(View.GONE);
        addressChrome.setVisibility(View.VISIBLE);
    }

    private class BrowserClient extends WebViewClient {
        final BrowserTab tab;
        BrowserClient(BrowserTab tab){this.tab=tab;}
        @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
            URI url=allowedRequest(request,tab.navigationOrigin);
            if(url!=null){
                if(request.isForMainFrame()&&tab.view==view){
                    if(isActive(tab,view))leaveWebFullscreen(true,false);
                    tab.navigationOrigin=url;
                }
                return false;
            }
            if(request.isForMainFrame()&&tab.view==view)blockHandoff(tab,"Only public HTTPS website addresses can open here.");
            return true;
        }
        @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
            URI address=allowedRequest(req,tab.navigationOrigin);
            if(address!=null){
                if(tab.mediaCaptureEnabled&&tab.view==view&&!req.isForMainFrame()&&"GET".equals(req.getMethod())){
                    tab.mediaEvidence.rememberAllowedGet(tab.mediaGeneration,address);
                }
                return null;
            }
            return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
        }
        @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon){
            if(tab.view!=view)return;
            if(isActive(tab,view)){closeHlsReview();leaveWebFullscreen(true,false);}
            tab.navigationGeneration++;
            if(!tab.mediaNavigationPrepared)resetMediaCapture(tab);
            tab.mediaNavigationPrepared=false;
            URI target=BrowserRules.browsingHttps(url);
            if(target==null){view.stopLoading();blockHandoff(tab,"This address was blocked.");return;}
            if(!url.equals(tab.loadedAddress))tab.handoffBlocked=false;
            if(!BrowserRules.typedGoogleSearch(target)&&!BrowserRules.googleVerification(target))tab.submittedGoogleSearch=null;
            tab.navigationOrigin=target;tab.site=null;tab.loadedAddress=url;
            if(isActive(tab,view)){closeFind();showControls();updateAddress(url);}
        }
        @Override public void onPageCommitVisible(WebView view,String url){
            if(tab.view!=view)return;
            URI current=BrowserRules.browsingHttps(url);
            if(current==null){view.stopLoading();return;}
            tab.navigationOrigin=current;tab.site=current;tab.loadedAddress=url;
            if(BrowserRules.googleVerification(current)){
                boolean retry=!tab.handoffBlocked&&BrowserRules.typedGoogleSearch(tab.submittedGoogleSearch);
                tabMessage(tab,retry?"Google is asking for verification. Complete it here, or open your search in another browser from Page actions."
                        :"Google is asking for verification. Complete it on this page.");
            }else tabMessage(tab,"");
            if(isActive(tab,view)){updateAddress(url);refreshBrowserBack();refreshCapturedMedia();}
        }
        @Override public void onReceivedSslError(WebView view,SslErrorHandler action,SslError error){
            action.cancel();
            if(tab.view==view)blockHandoff(tab,"The site's secure connection could not be verified.");
        }
        @Override public void onReceivedHttpAuthRequest(WebView view,HttpAuthHandler handler,String host,String realm){
            handler.cancel();
            if(tab.view==view)blockHandoff(tab,"This site's network sign-in is not supported.");
        }
        @Override public void onReceivedError(WebView view,WebResourceRequest req,WebResourceError error){
            if(req.isForMainFrame()&&tab.view==view)blockHandoff(tab,"Couldn't load this page. Check the address and your connection.");
        }
        @Override public void onReceivedHttpError(WebView view,WebResourceRequest req,WebResourceResponse response){
            if(req.isForMainFrame()&&tab.view==view){
                if(isActive(tab,view)){closeHlsReview();leaveWebFullscreen(true,false);}
                // Google may render its interactive verification page with a 429 response.
                if(response.getStatusCode()!=429||!BrowserRules.googleVerification(BrowserRules.browsingHttps(req.getUrl().toString())))
                    tab.handoffBlocked=true;
            }
        }
        @Override public void doUpdateVisitedHistory(WebView view,String url,boolean reload){
            if(tab.view!=view)return;
            URI tracked=BrowserRules.browsingHttps(url);
            if(tracked!=null&&url.equals(view.getUrl())){
                if(!url.equals(tab.loadedAddress)){
                    tab.navigationGeneration++;
                    if(isActive(tab,view)){closeHlsReview();leaveWebFullscreen(true,false);closeFind();}
                }
                tab.loadedAddress=url;
                if(tab.site!=null&&tab.site.getHost().equalsIgnoreCase(tracked.getHost())
                        &&tab.site.getPort()==tracked.getPort())tab.site=tracked;
                if(isActive(tab,view))updateAddress(url);
            }
            if(isActive(tab,view))refreshBrowserBack();
        }
        @Override public void onPageFinished(WebView view,String url){
            if(isActive(tab,view))refreshBrowserBack();
        }
        @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){
            if(tab.view==view){
                tab.site=null;
                if(isActive(tab,view)){closeHlsReview();leaveWebFullscreen(true,false);closeFind();}
                destroyWeb(tab);
                tabMessage(tab,"The web renderer closed. Enter a URL or search to restart it.");
            }
            return true;
        }
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.O_MR1)
    private final class SafeBrowsingClient extends BrowserClient {
        SafeBrowsingClient(BrowserTab tab){super(tab);}
        @Override public void onSafeBrowsingHit(WebView view,WebResourceRequest req,int threat,SafeBrowsingResponse response){
            response.backToSafety(false);
            if(tab.view==view)blockHandoff(tab,"Android Safe Browsing blocked this page.");
        }
    }

    private void showTabs(){
        if(chromeSheetShowing())return;
        showControls();
        AppSheet sheet=new AppSheet(this,"Browser tabs");
        for(int i=0;i<sessions.size();i++){
            BrowserTab tab=sessions.get(i);
            URI known=tab.pendingLink!=null?tab.pendingLink
                    :tab.site!=null?tab.site:BrowserRules.browsingHttps(tab.loadedAddress);
            String title=(i+1)+". "+(known==null?"New tab":known.getHost())
                    +(tab.pendingLink==null?"":" · Not loaded");
            Button row=sheetRow(sheet,title,R.drawable.ic_windows,GroupedSurface.position(i,sessions.size()),
                    tab==active,()->{sheet.dismiss();selectTab(tab);});
            row.setSelected(tab==active);
            if(tab==active)row.setContentDescription(title+I18n.t(", current tab"));
        }
        BrowserClosedTabs.Entry previous=closedTabs.latest();
        if(previous!=null){
            sheetRow(sheet,"Reopen closed tab…",R.drawable.ic_history,GroupedSurface.START,false,
                    ()->{sheet.dismiss();reviewClosedTab(previous);}).setEnabled(canReopenTab());
            sheetRow(sheet,"Clear closed tabs",R.drawable.ic_close,GroupedSurface.END,false,
                    ()->{sheet.dismiss();closedTabs.clear();});
        }
        sheet.action(I18n.t("Close current"),false,false,this::closeCurrentTab);
        sheet.action(I18n.t("New tab"),true,false,this::newTab).setEnabled(sessions.size()<MAX_TABS);
        tabPicker=sheet;
        sheet.setOnDismissListener(d->{if(tabPicker==sheet)tabPicker=null;});
        sheet.show();
    }

    private void showPageActions(){
        if(chromeSheetShowing())return;
        showControls();
        leaveAddress();
        AppSheet sheet=new AppSheet(this,"Page actions");
        PageContext page=currentPage();
        if(page!=null){
            TextView host=sheet.text(page.page.getHost(),13,theme.muted);
            host.setPaddingRelative(dp(8),0,dp(8),dp(8));
            sheet.content.addView(host);
        }
        List<Runnable> actions=new ArrayList<>();
        List<String> titles=new ArrayList<>();
        List<Integer> glyphs=new ArrayList<>();
        titles.add("New tab");glyphs.add(R.drawable.ic_windows);actions.add(this::newTab);
        titles.add("Browser tabs, "+sessions.size()+" open");glyphs.add(R.drawable.ic_windows);actions.add(this::showTabs);
        titles.add("Bookmarks");glyphs.add(R.drawable.ic_bookmark);actions.add(this::showBookmarks);
        titles.add(showingQueue?"Back to browser":"Downloads");glyphs.add(R.drawable.ic_archive);
        actions.add(()->setQueue(!showingQueue));
        if(!showingQueue&&web!=null&&web.canGoBack()){
            titles.add("Back");glyphs.add(R.drawable.ic_back);actions.add(this::handleBrowserBack);
        }
        if(!showingQueue&&web!=null&&BrowserRules.browsingHttps(web.getUrl())!=null){
            boolean loading=progress.getVisibility()==View.VISIBLE;
            titles.add(loading?"Stop loading":"Reload");glyphs.add(loading?R.drawable.ic_close:R.drawable.ic_refresh);
            actions.add(()->{
                if(showingQueue||web==null||BrowserRules.browsingHttps(web.getUrl())==null)return;
                if(loading){web.stopLoading();progress.setVisibility(View.GONE);}
                else {leaveAddress();beginNavigation(active);web.reload();}
            });
        }
        if(!showingQueue&&web!=null&&web.canGoForward()){
            titles.add("Forward");glyphs.add(R.drawable.ic_chevron_right);
            actions.add(()->{
                if(!showingQueue&&web!=null&&web.canGoForward()){
                    leaveAddress();beginNavigation(active);web.goForward();
                }
            });
        }
        if(page!=null){
            if(web.canGoBack()||web.canGoForward()){
                titles.add("Pages in this tab");glyphs.add(R.drawable.ic_history);actions.add(this::showPageHistory);
            }
            if(reviewablePage(page)){
                titles.add(getString(R.string.browser_fullscreen_assist));glyphs.add(R.drawable.ic_preview_focus);
                actions.add(()->armFullscreenAssistance(page));
            }
            titles.add("Find in page");glyphs.add(R.drawable.ic_search);actions.add(()->openFind(page));
            if(page.tab.desktopAgent!=null&&page.view.getProgress()==100){
                titles.add(page.tab.desktop?"Mobile site":"Desktop site");glyphs.add(R.drawable.ic_browser_desktop);
                actions.add(()->reviewSiteMode(page));
            }
            titles.add("Copy link");glyphs.add(R.drawable.ic_copy);actions.add(()->reviewPageLink(page,false));
            titles.add("Share link");glyphs.add(R.drawable.ic_share);actions.add(()->reviewPageLink(page,true));
            if(canRetryGoogleSearch(page)){
                titles.add("Open search in browser");glyphs.add(R.drawable.ic_browser_external);
                actions.add(()->reviewGoogleSearch(page));
            }else if(reviewablePage(page)){
                titles.add("Open in browser…");glyphs.add(R.drawable.ic_browser_external);
                actions.add(()->reviewExternalPage(page));
            }
            if(Build.VERSION.SDK_INT>=29){
                titles.add("Video downloads");glyphs.add(R.drawable.ic_video);actions.add(()->inspectMedia(page));
            }
        }
        titles.add(keepControlsVisible?"Auto-hide controls on scroll":"Keep controls visible");glyphs.add(R.drawable.ic_options);
        actions.add(()->{keepControlsVisible=!keepControlsVisible;showControls();});
        for(int i=0;i<actions.size();i++){
            Runnable action=actions.get(i);
            sheetRow(sheet,titles.get(i),glyphs.get(i),GroupedSurface.position(i,actions.size()),false,
                    ()->{sheet.dismiss();action.run();}).setEnabled(i!=0||sessions.size()<MAX_TABS);
        }
        pagePicker=sheet;
        sheet.setOnDismissListener(d->{if(pagePicker==sheet)pagePicker=null;});
        sheet.show();
    }

    private static String historyUrl(WebBackForwardList list,int index){
        if(index<0||index>=list.getSize())return null;
        WebHistoryItem item=list.getItemAtIndex(index);
        return item==null?null:item.getUrl();
    }

    private boolean showPageHistory(){
        if(chromeSheetShowing()||findPage!=null||fullscreen!=null)return false;
        PageContext source=currentPage();
        if(source==null||source.tab.handoffBlocked||source.view.getProgress()!=100
                ||(!source.view.canGoBack()&&!source.view.canGoForward()))return false;
        WebBackForwardList stack=source.view.copyBackForwardList();
        if(!source.url.equals(historyUrl(stack,stack.getCurrentIndex())))return false;
        List<BrowserTabHistory.Entry> entries=BrowserTabHistory.snapshot(stack.getCurrentIndex(),stack.getSize(),i->historyUrl(stack,i));
        if(entries.isEmpty())return false;
        showControls();leaveAddress();
        AppSheet sheet=new AppSheet(this,"Pages in this tab");
        TextView note=sheet.text(I18n.t("Jump to an earlier or later page. This list only uses this tab’s current navigation."),13,theme.muted);
        note.setPaddingRelative(dp(8),0,dp(8),dp(8));sheet.content.addView(note);
        for(boolean back:new boolean[]{true,false}){
            List<BrowserTabHistory.Entry> section=new ArrayList<>();
            for(BrowserTabHistory.Entry entry:entries)if((entry.to<entry.from)==back)section.add(entry);
            if(section.isEmpty())continue;
            TextView heading=sheet.text(back?I18n.t("Earlier"):I18n.t("Later"),13,theme.muted);
            heading.setPaddingRelative(dp(8),dp(8),dp(8),dp(8));sheet.content.addView(heading);
            for(int i=0;i<section.size();i++){
                BrowserTabHistory.Entry entry=section.get(i);
                Button row=sheetRow(sheet,entry.label,back?R.drawable.ic_back:R.drawable.ic_chevron_right,
                        GroupedSurface.position(i,section.size()),false,()->{
                            sheet.dismiss();
                            if(!source.stillCurrent()||source.tab.handoffBlocked||source.view.getProgress()!=100)return;
                            WebBackForwardList fresh=source.view.copyBackForwardList();
                            if(!source.url.equals(historyUrl(fresh,fresh.getCurrentIndex())))return;
                            int offset=entry.offset(fresh.getCurrentIndex(),fresh.getSize(),j->historyUrl(fresh,j));
                            if(offset==0||!source.view.canGoBackOrForward(offset))return;
                            leaveAddress();beginNavigation(source.tab);source.view.goBackOrForward(offset);
                        });
                row.setSingleLine();
                row.setEllipsize(TextUtils.TruncateAt.END);
            }
        }
        sheet.action(I18n.t("Done"),false,false,null);
        historyPicker=sheet;
        sheet.setOnDismissListener(d->{if(historyPicker==sheet)historyPicker=null;});
        sheet.show();
        return true;
    }

    private void createFindBar(){
        findBar=new LinearLayout(this);findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setPaddingRelative(dp(6),0,dp(6),0);findBar.setBackgroundColor(theme.chrome);
        findText=new EditText(this);
        findText.setTextSize(14);findText.setSingleLine();findText.setTextColor(theme.ink);
        findText.setTypeface(getResources().getFont(R.font.inter));findText.setHintTextColor(theme.muted);
        findText.setHint(I18n.t("Find on page"));findText.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        findText.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        findText.setSaveEnabled(false);findText.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if(Build.VERSION.SDK_INT>=30)findText.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        findText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        findText.setBackground(theme.searchFieldBackground(dp(22),dp(1)));findText.setPaddingRelative(dp(10),0,dp(10),0);
        findBar.addView(findText,new LinearLayout.LayoutParams(0,dp(48),1));
        findText.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                if(findPage==null)return;
                findGeneration++;main.removeCallbacks(findSoon);resetMatches("");
                if(s.length()==0){findPage.view.clearMatches();return;}
                main.postDelayed(findSoon,130);
            }
            @Override public void afterTextChanged(Editable text){}
        });
        findText.setOnEditorActionListener((field,id,event)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH && (event==null||event.getKeyCode()!=KeyEvent.KEYCODE_ENTER))return false;
            if(event==null||event.getAction()==KeyEvent.ACTION_UP){main.removeCallbacks(findSoon);searchPage();}
            return true;
        });
        matchStatus=label("",theme.muted,12);
        matchStatus.setGravity(Gravity.CENTER);matchStatus.setSingleLine();matchStatus.setEllipsize(TextUtils.TruncateAt.END);
        matchStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        findBar.addView(matchStatus,new LinearLayout.LayoutParams(dp(56),dp(48)));
        findPrevious=iconButton("Previous match",R.drawable.ic_chevron_right,false,v->moveFind(false));
        // Mirror a square glyph while keeping the same 48 dp touch bounds.
        findPrevious.setScaleX(-1f);
        findNext=iconButton("Next match",R.drawable.ic_chevron_right,false,v->moveFind(true));
        findBar.addView(findPrevious,new LinearLayout.LayoutParams(dp(48),dp(48)));
        findBar.addView(findNext,new LinearLayout.LayoutParams(dp(48),dp(48)));
        findBar.addView(iconButton("Close find",R.drawable.ic_close,false,v->closeFind()),
                new LinearLayout.LayoutParams(dp(48),dp(48)));
        resetMatches("");findBar.setVisibility(View.GONE);
        root.addView(findBar,new LinearLayout.LayoutParams(-1,dp(48)));
    }

    private void openFind(PageContext page){
        if(!page.stillCurrent())return;
        closeFind();leaveAddress();showControls();
        findPage=page;findBar.setVisibility(View.VISIBLE);findText.requestFocus();
        InputMethodManager keyboard=getSystemService(InputMethodManager.class);
        if(keyboard!=null)findText.post(()->{if(findPage==page)keyboard.showSoftInput(findText,InputMethodManager.SHOW_IMPLICIT);});
        refreshBrowserBack();
    }

    private void resetMatches(String text){
        matchStatus.setText(text);
        matchStatus.setContentDescription(text.isEmpty()?null:text);
        findPrevious.setEnabled(false);findNext.setEnabled(false);
    }

    private void searchPage(){
        PageContext page=findPage;
        if(page==null||!page.stillCurrent()){closeFind();return;}
        String term=findText.getText().toString();
        if(term.isEmpty()){page.view.clearMatches();resetMatches("");return;}
        long token=++findGeneration;
        resetMatches("…");
        page.view.setFindListener((index,total,done)->{
            if(done&&findPage==page&&token==findGeneration&&page.stillCurrent()){
                matchStatus.setText(total>0?(index+1)+"/"+total:"0");
                matchStatus.setContentDescription(total>0?I18n.t("Match ")+(index+1)+I18n.t(" of ")+total:I18n.t("No matches"));
                findPrevious.setEnabled(total>1);findNext.setEnabled(total>1);
            }
        });
        page.view.findAllAsync(term); // WebView's local page search; no new address or request.
    }

    private void moveFind(boolean forward){
        PageContext page=findPage;
        if(page!=null&&page.stillCurrent())page.view.findNext(forward);
        else closeFind();
    }

    private void closeFind(){
        PageContext previous=findPage;
        if(previous==null)return;
        findPage=null;findGeneration++;main.removeCallbacks(findSoon);
        if(previous.tab.view==previous.view){
            previous.view.setFindListener(null);previous.view.clearMatches();
        }
        if(findText.hasFocus()){
            InputMethodManager keyboard=getSystemService(InputMethodManager.class);
            if(keyboard!=null)keyboard.hideSoftInputFromWindow(findText.getWindowToken(),0);
            root.requestFocus();
        }
        findText.setText("");resetMatches("");findBar.setVisibility(View.GONE);
        refreshBrowserBack();
    }

    private void reviewSiteMode(PageContext page){
        if(!page.stillCurrent()||page.tab.desktopAgent==null||page.view.getProgress()!=100)return;
        closeFind();
        boolean desktop=!page.tab.desktop;
        AppSheet dialog=new AppSheet(this,desktop?"Request desktop site?":"Return to mobile site?");
        dialog.content.addView(dialog.text(I18n.t("This tab requests the ")+(desktop?I18n.t("desktop"):I18n.t("mobile"))
                +I18n.t(" layout. The site decides what it shows. Reopening the page can discard unsent form changes."),14,theme.ink));
        dialog.action(I18n.t("Cancel"),false,false,null);
        dialog.action(desktop?I18n.t("Request desktop site"):I18n.t("Use mobile site"),true,false,()->{
            if(!page.stillCurrent()||page.view.getProgress()!=100)return;
            // WebView may restart an in-progress load from setUserAgentString; never change it while loading.
            page.view.stopLoading();
            leaveAddress();
            page.tab.desktop=desktop;
            applySiteMode(page.tab,page.view.getSettings(),desktop);
            // Open the checked URL as a fresh navigation; do not replay a past POST.
            navigate(page.page);
        });
        showApproval(dialog);
    }

    private static void applySiteMode(BrowserTab tab,WebSettings settings,boolean desktop){
        settings.setUserAgentString(desktop?tab.desktopAgent:tab.mobileAgent);
        settings.setUseWideViewPort(desktop||tab.mobileWide);
        settings.setLoadWithOverviewMode(desktop||tab.mobileOverview);
    }

    private void reviewPageLink(PageContext page,boolean share){
        if(!page.stillCurrent())return;
        closeFind();
        AppSheet dialog=new AppSheet(this,share?"Share this link?":"Copy this link?");
        dialog.content.addView(dialog.text(I18n.t("The full address may include account or tracking details. Review it before continuing."),14,theme.muted));
        TextView link=dialog.text(page.url,14,theme.ink);
        dialog.content.addView(link);
        dialog.action(I18n.t("Cancel"),false,false,null);
        dialog.action(share?I18n.t("Choose app"):I18n.t("Copy link"),true,false,()->{
            if(!page.stillCurrent())return;
            if(share){
                Intent text=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,page.url);
                try{startActivity(Intent.createChooser(text,I18n.t("Share page link")));}
                catch(RuntimeException unavailable){Toast.makeText(this,I18n.t("No app can share this link."),Toast.LENGTH_SHORT).show();}
            }else{
                ClipboardManager clipboard=getSystemService(ClipboardManager.class);
                if(clipboard==null)return;
                ClipData clip=ClipData.newPlainText(I18n.t("Page link"),page.url);
                PersistableBundle metadata=new PersistableBundle();
                metadata.putBoolean("android.content.extra.IS_SENSITIVE",true);
                clip.getDescription().setExtras(metadata);
                try{
                    clipboard.setPrimaryClip(clip);
                    if(Build.VERSION.SDK_INT<33)Toast.makeText(this,I18n.t("Link copied"),Toast.LENGTH_SHORT).show();
                }catch(RuntimeException unavailable){Toast.makeText(this,I18n.t("Couldn't copy this link."),Toast.LENGTH_SHORT).show();}
            }
        });
        showApproval(dialog);
    }

    private boolean reviewablePage(PageContext page){
        return page!=null&&page.stillCurrent()&&!page.tab.handoffBlocked&&page.tab.notice.isEmpty()
                &&notice.getVisibility()!=View.VISIBLE&&page.view.getProgress()==100
                &&page.url.startsWith("https://");
    }

    private boolean canRetryGoogleSearch(PageContext page){
        return page!=null&&page.stillCurrent()&&!page.tab.handoffBlocked&&BrowserRules.googleVerification(page.page)
                &&BrowserRules.typedGoogleSearch(page.tab.submittedGoogleSearch);
    }

    private void reviewGoogleSearch(PageContext page){
        if(!canRetryGoogleSearch(page))return;
        URI query=page.tab.submittedGoogleSearch;
        AppSheet dialog=new AppSheet(this,"Open your search in another browser?");
        dialog.content.addView(dialog.text(I18n.t("Only the original Google search goes to the browser you choose. You may still need to complete verification."),14,theme.muted));
        dialog.content.addView(dialog.text(query.toASCIIString(),14,theme.ink));
        dialog.action(I18n.t("Cancel"),false,false,null);
        dialog.action(I18n.t("Choose browser"),true,false,()->{
            if(canRetryGoogleSearch(page)&&query.equals(page.tab.submittedGoogleSearch))openReviewedAddress(query.toASCIIString());
        });
        showApproval(dialog);
    }

    private void reviewExternalPage(PageContext page){
        if(!reviewablePage(page))return;
        closeFind();leaveAddress();
        AppSheet dialog=new AppSheet(this,"Open in another browser?");
        dialog.content.addView(dialog.text(I18n.t("Choose a browser in Android. Other apps that handle this link may also appear. Anything sends only the address. Review it for account or tracking details."),14,theme.muted));
        dialog.content.addView(dialog.text(page.url,14,theme.ink));
        dialog.action(I18n.t("Cancel"),false,false,null);
        dialog.action(I18n.t("Choose browser"),true,false,()->{
            if(!reviewablePage(page))return;
            openReviewedAddress(page.url);
        });
        showApproval(dialog);
    }

    private void openReviewedAddress(String address){
        Intent chooser=BrowserExternalLink.chooser(address);
        if(chooser==null)return;
        try{startActivity(chooser);}
        catch(RuntimeException unavailable){Toast.makeText(this,I18n.t("No app could open this HTTPS link."),Toast.LENGTH_SHORT).show();}
    }

    private boolean chromeSheetShowing(){
        return fullscreenConsent!=null||(hlsSheet!=null&&hlsSheet.isShowing())||(tabPicker!=null&&tabPicker.isShowing())||(pagePicker!=null&&pagePicker.isShowing())
                ||(bookmarkPicker!=null&&bookmarkPicker.isShowing())||(linkPicker!=null&&linkPicker.isShowing())
                ||(mediaPicker!=null&&mediaPicker.isShowing())||(historyPicker!=null&&historyPicker.isShowing())
                ||(approval!=null&&approval.isShowing());
    }

    private List<URI> bookmarks(){
        String encoded=getSharedPreferences(BOOKMARKS_PREF,MODE_PRIVATE).getString("pages","");
        return BrowserBookmarks.decode(encoded);
    }

    private void storeBookmarks(List<URI> pages){
        getSharedPreferences(BOOKMARKS_PREF,MODE_PRIVATE).edit()
                .putString("pages",BrowserBookmarks.encode(pages)).apply();
    }

    private void showBookmarks(){
        if(chromeSheetShowing())return;
        showControls();
        AppSheet sheet=new AppSheet(this,"Bookmarks");
        List<URI> pages=bookmarks();
        URI committed=showingQueue?null:active.site;
        if(committed!=null&&BrowserRules.browsingHttps(committed.toASCIIString())==null)committed=null;
        if(pages.isEmpty()){
            TextView empty=sheet.text(I18n.t("No bookmarks yet. Save a page to find it here later."),13,theme.muted);
            empty.setPaddingRelative(dp(8),dp(8),dp(8),dp(4));
            sheet.content.addView(empty);
        }else for(int i=0;i<pages.size();i++){
            URI uri=pages.get(i);
            String title=uri.getHost()+(uri.getPort()!=-1&&uri.getPort()!=443?":"+uri.getPort():"");
            String path=uri.getRawPath();
            if(path!=null&&path.length()>1)title+=path.length()>120?path.substring(0,117)+"…":path;
            LinearLayout item=new LinearLayout(this);item.setGravity(Gravity.CENTER_VERTICAL);
            GroupedSurface.bind(item,theme,GroupedSurface.position(i,pages.size()),false);
            Button open=button(title,v->{sheet.dismiss();navigate(uri);});
            open.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);open.setPaddingRelative(dp(12),0,dp(4),0);
            open.setContentDescription(I18n.t("Open bookmark: ")+title);
            item.addView(open,new LinearLayout.LayoutParams(0,dp(48),1));
            item.addView(iconButton("Remove bookmark: "+title,R.drawable.ic_delete,false,v->{
                storeBookmarks(BrowserBookmarks.remove(bookmarks(),uri));
                sheet.dismiss();showBookmarks();
            }),new LinearLayout.LayoutParams(dp(48),dp(48)));
            LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(-1,dp(48));space.bottomMargin=dp(2);
            sheet.content.addView(item,space);
        }
        URI selected=committed;
        sheet.action(I18n.t("Done"),false,false,null);
        sheet.action(I18n.t("Save page"),true,false,()->{
            if(selected==null)return;
            List<URI> after=BrowserBookmarks.add(bookmarks(),selected);
            storeBookmarks(after);
            if(after.contains(selected))android.widget.Toast.makeText(this,I18n.t("Bookmark saved"),android.widget.Toast.LENGTH_SHORT).show();
        }).setEnabled(selected!=null);
        bookmarkPicker=sheet;
        sheet.setOnDismissListener(d->{if(bookmarkPicker==sheet)bookmarkPicker=null;});
        sheet.show();
    }

    private Button sheetRow(AppSheet sheet,String title,int glyph,int edges,boolean selected,Runnable action){
        Button row=button(title,v->action.run());
        row.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        row.setPaddingRelative(dp(12),0,dp(12),0);
        row.setTextColor(actionInk());
        android.graphics.drawable.Drawable icon=getDrawable(glyph).mutate();
        icon.setBounds(0,0,dp(22),dp(22));icon.setTint(theme.accent);
        row.setCompoundDrawablesRelative(icon,null,null,null);row.setCompoundDrawablePadding(dp(12));
        GroupedSurface.bind(row,theme,edges,selected);
        LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(-1,dp(48));space.bottomMargin=dp(2);
        sheet.content.addView(row,space);
        return row;
    }

    private void newTab(){
        if(sessions.size()>=MAX_TABS)return;
        BrowserTab tab=new BrowserTab();
        sessions.add(tab);
        switchTab(tab);
    }

    private void closeCurrentTab(){
        PageContext committed=currentPage();
        if(reviewablePage(committed))closedTabs.remember(committed.url);
        BrowserTab previous=active;
        int oldIndex=sessions.indexOf(previous);
        sessions.remove(oldIndex);
        destroyWeb(previous);
        if(sessions.isEmpty())sessions.add(new BrowserTab());
        switchTab(sessions.get(Math.min(oldIndex,sessions.size()-1)));
    }

    private boolean blankForReopen(){
        return sessions.size()==1&&web!=null&&web.getUrl()==null&&!showingQueue
                &&active.site==null&&active.loadedAddress.isEmpty()&&active.draft==null&&active.pendingLink==null;
    }

    private boolean canReopenTab(){return sessions.size()<MAX_TABS||blankForReopen();}

    private void reviewClosedTab(BrowserClosedTabs.Entry entry){
        if(!foreground||isFinishing()||closedTabs.latest()!=entry||!canReopenTab())return;
        closeFind();leaveAddress();
        BrowserTab selected=active;
        long navigation=selected.navigationGeneration,chrome=chromeGeneration;
        AppSheet dialog=new AppSheet(this,"Reopen closed tab?");
        dialog.content.addView(dialog.text(I18n.t("Opens this address as a fresh page. The old tab’s history, forms and page state won’t return."),14,theme.muted));
        dialog.content.addView(dialog.text(entry.url.toString(),14,theme.ink));
        dialog.action(I18n.t("Cancel"),false,false,null);
        dialog.action(I18n.t("Reopen page"),true,false,()->{
            if(!foreground||isFinishing()||active!=selected||chromeGeneration!=chrome
                    ||selected.navigationGeneration!=navigation||!canReopenTab())return;
            URI url=closedTabs.take(entry);
            if(url==null)return;
            if(!blankForReopen())newTab();
            if(web!=null)navigate(url);
            else closedTabs.remember(url.toString());
        });
        showApproval(dialog);
    }

    private void selectTab(BrowserTab tab){
        if(!foreground||isFinishing()||!sessions.contains(tab))return;
        switchTab(tab);
        // An explicit tab selection may load its pending link. Cleanup, closing another tab,
        // display recreation and activity restoration never consume the pending address.
        if(active==tab&&web!=null&&tab.pendingLink!=null&&tab.draft==null)navigate(tab.pendingLink);
    }

    private void openLinkInTab(PageContext source,URI url,boolean background){
        if(!reviewablePage(source)||sessions.size()>=MAX_TABS
                ||BrowserRules.publicFileLink(url.toASCIIString())==null)return;
        BrowserTab beside=new BrowserTab();
        beside.pendingLink=url;
        beside.notice="Link ready. Press Go on the keyboard to open it.";
        sessions.add(sessions.indexOf(source.tab)+1,beside);
        if(background){
            Toast.makeText(this,I18n.t("Link added to tabs. It loads when you open it."),Toast.LENGTH_SHORT).show();
        }else selectTab(beside);
    }

    private void switchTab(BrowserTab tab){
        closeHlsReview();
        leaveWebFullscreen(true,false);closeFind();showControls();
        if(active!=tab){
            chromeGeneration++;
            leaveAddress();
            if(web!=null){web.onPause();web.setVisibility(View.GONE);}
            active=tab;web=tab.view;
        }else leaveAddress();
        if(showingQueue)setQueue(false);
        if(web==null)createWebView();
        if(web!=null){
            web.setVisibility(View.VISIBLE);
            if(foreground)web.onResume();
            progress.setProgress(web.getProgress());
            progress.setVisibility(web.getUrl()!=null&&web.getProgress()<100?View.VISIBLE:View.GONE);
        }
        displayAddress(tab.draft!=null?tab.draft:tabAddress(tab));
        message(tab.notice);
        refreshCapturedMedia();
        refreshBrowserBack();
    }

    private void blockHandoff(BrowserTab tab,String text){
        // A late display/commit callback may clear chrome copy, but cannot make this attempt eligible.
        if(active==tab){closeHlsReview();leaveWebFullscreen(true,false);}
        tab.handoffBlocked=true;tabMessage(tab,text);
    }

    private void tabMessage(BrowserTab tab,String text){
        tab.notice=text;
        if(active==tab&&!showingQueue)message(text);
    }

    private void openAddress(){
        URI uri=BrowserRules.submittedAddress(address.getText().toString());
        if(uri==null){
            if(showingQueue)message("Enter search words or a public HTTPS URL. This input was not sent.");
            else tabMessage(active,"Enter search words or a public HTTPS URL. This input was not sent.");
            return;
        }
        navigate(uri,BrowserRules.typedGoogleSearch(uri));
    }

    private void beginNavigation(BrowserTab tab){
        if(active==tab){closeHlsReview();leaveWebFullscreen(true,false);closeFind();showControls();}
        tab.navigationGeneration++;
        tab.site=null;tab.draft=null;tab.pendingLink=null;tab.handoffBlocked=false;tab.submittedGoogleSearch=null;
        resetMediaCapture(tab);
        tab.mediaNavigationPrepared=true;
    }

    private void navigate(URI uri){navigate(uri,false);}

    private void navigate(URI uri,boolean typedSearch){
        if(uri==null||BrowserRules.browsingHttps(uri.toASCIIString())==null)return;
        showControls();
        leaveAddress();
        if(showingQueue)setQueue(false);
        if(web==null)createWebView();
        if(web!=null){
            String target=uri.toASCIIString();
            beginNavigation(active);
            if(typedSearch)active.submittedGoogleSearch=uri;
            active.navigationOrigin=uri;active.loadedAddress=target;
            updateAddress(target);
            tabMessage(active,"");
            web.loadUrl(target);
        }
    }

    private void leaveAddress(){
        root.requestFocus();
        InputMethodManager keyboard=getSystemService(InputMethodManager.class);
        if(keyboard!=null)keyboard.hideSoftInputFromWindow(address.getWindowToken(),0);
    }

    private static String tabAddress(BrowserTab tab){
        return tab.pendingLink==null?tab.loadedAddress:tab.pendingLink.toASCIIString();
    }

    private void updateAddress(String url){
        if(!address.hasFocus()&&active.draft==null)displayAddress(url);
    }

    private void displayAddress(String text){
        updatingAddress=true;
        try{address.setText(text);}finally{updatingAddress=false;}
    }

    private final class PageContext {
        final BrowserTab tab=active;
        final WebView view=web;
        final URI page;
        final String url;
        final long navigation=tab.navigationGeneration, chrome=chromeGeneration;
        PageContext(URI page,String url){this.page=page;this.url=url;}
        boolean stillCurrent(){
            return foreground&&!isFinishing()&&!showingQueue&&isActive(tab,view)&&chrome==chromeGeneration
                    &&navigation==tab.navigationGeneration&&page.equals(tab.site)&&url.equals(view.getUrl());
        }
    }

    private PageContext currentPage(){
        if(!foreground||showingQueue||web==null||active.site==null)return null;
        String url=web.getUrl();
        URI validated=BrowserRules.browsingHttps(url);
        return validated!=null&&validated.equals(active.site)?new PageContext(validated,url):null;
    }

    private boolean onPageLongPress(BrowserTab tab,WebView view){
        if(!isActive(tab,view)||chromeSheetShowing())return false;
        PageContext context=currentPage();
        if(context==null)return false;
        showControls();
        WebView.HitTestResult hit=view.getHitTestResult();
        if(hit==null||hit.getType()!=WebView.HitTestResult.SRC_ANCHOR_TYPE)return false;
        URI link=BrowserRules.publicFileLink(hit.getExtra());
        if(link==null)return false;
        AppSheet sheet=new AppSheet(this,"Link actions");
        TextView destination=sheet.text(link.toString(),13,theme.muted);
        destination.setMaxLines(3);destination.setEllipsize(TextUtils.TruncateAt.END);
        destination.setPaddingRelative(dp(8),0,dp(8),dp(8));sheet.content.addView(destination);
        boolean newTabAvailable=reviewablePage(context);
        sheetRow(sheet,"Open link",R.drawable.ic_chevron_right,GroupedSurface.START,false,()->{
            sheet.dismiss();if(context.stillCurrent())navigate(link);
        });
        if(newTabAvailable){
            sheetRow(sheet,"Open in new tab",R.drawable.ic_windows,GroupedSurface.SOFT,false,()->{
                sheet.dismiss();openLinkInTab(context,link,false);
            }).setEnabled(sessions.size()<MAX_TABS);
            sheetRow(sheet,"Add background tab",R.drawable.ic_windows,GroupedSurface.SOFT,false,()->{
                sheet.dismiss();openLinkInTab(context,link,true);
            }).setEnabled(sessions.size()<MAX_TABS);
        }
        sheetRow(sheet,"Download link…",R.drawable.ic_archive,GroupedSurface.END,false,()->{
            sheet.dismiss();if(context.stillCurrent())offer(link.toASCIIString(),null,null,-1);
        });
        TextView note=sheet.text(I18n.t("A webpage link may save HTML rather than a file. Review the destination before downloading."),12,theme.muted);
        note.setPaddingRelative(dp(8),dp(8),dp(8),0);sheet.content.addView(note);
        linkPicker=sheet;
        sheet.setOnDismissListener(d->{if(linkPicker==sheet)linkPicker=null;});
        sheet.show();
        return true;
    }

    private void discoverHls(PageContext context){
        if(Build.VERSION.SDK_INT<29||!reviewablePage(context)||chromeSheetShowing())return;
        try{
            context.view.evaluateJavascript(BrowserHlsDiscovery.SCRIPT,result->{
                if(!reviewablePage(context)||chromeSheetShowing())return;
                List<URI> candidates=BrowserHlsDiscovery.parse(result);
                AppSheet sheet=new AppSheet(this,"HLS video");
                sheet.content.addView(sheet.text(candidates.isEmpty()
                        ?I18n.t("No public HLS playlist was declared on this page.")
                        :I18n.t("Choose a public playlist to check. No video segments will be requested yet."),13,theme.muted));
                for(int i=0;i<candidates.size();i++){
                    URI candidate=candidates.get(i);
                    sheetRow(sheet,(i+1)+". "+candidate.getHost()+" · "+hlsFilename(candidate),
                            R.drawable.ic_video,GroupedSurface.position(i,candidates.size()),false,()->{
                                sheet.dismiss();
                                inspectHls(context,candidate,null,null,null);
                            });
                }
                sheet.action(I18n.t("Done"),false,false,null);
                showHlsSheet(sheet);
            });
        }catch(RuntimeException unavailable){hlsNotice("Could not check this page for public HLS playlists.");}
    }

    private void inspectHls(PageContext context,URI url,BrowserHlsPlan.Playlist master,BrowserHlsPlan.Variant variant,
            BrowserDownloadProtocol.PlaybackContext playback){
        if(!reviewablePage(context))return;
        AppSheet loading=new AppSheet(this,"Checking HLS playlist");
        loading.content.addView(loading.text(url.getHost()+I18n.t(" · No video will be saved until you confirm."),13,theme.muted));
        loading.action(I18n.t("Cancel"),false,false,null);
        showHlsSheet(loading);
        hlsInspection=BrowserHlsJob.inspect(url,master,variant,playback,(request,plan,error)->main.post(()->{
            if(hlsInspection!=request)return;
            boolean show=hlsSheet==loading&&loading.isShowing()&&reviewablePage(context);
            closeHlsReview();
            if(!show)return;
            if(plan==null){hlsNotice(error);return;}
            if(plan.isMaster()){
                AppSheet variants=new AppSheet(this,"Choose HLS quality");
                variants.content.addView(variants.text(I18n.t("These sizes and bitrates come from the playlist. The selected variant is checked separately."),13,theme.muted));
                for(int i=0;i<plan.variants.size();i++){
                    BrowserHlsPlan.Variant option=plan.variants.get(i);
                    sheetRow(variants,hlsQuality(option),R.drawable.ic_video,GroupedSurface.position(i,plan.variants.size()),false,()->{
                        variants.dismiss();inspectHls(context,option.uri,plan,option,playback);
                    });
                }
                variants.action(I18n.t("Cancel"),false,false,null);
                showHlsSheet(variants);
            }else confirmHls(context,plan,variant,playback);
        }));
    }

    private void confirmHls(PageContext context,BrowserHlsPlan.Playlist plan,BrowserHlsPlan.Variant variant,
            BrowserDownloadProtocol.PlaybackContext playback){
        if(!reviewablePage(context))return;
        BrowserDownloadService.Job refresh=refreshJob(true);
        AppSheet review=new AppSheet(this,refresh==null?"Save HLS video?":getString(R.string.browser_download_use_link));
        String item=hlsFilename(plan.uri);
        String stem=item.toLowerCase(java.util.Locale.ROOT).endsWith(".m3u8")
                ?item.substring(0,item.length()-".m3u8".length()):item;
        String token=UUID.randomUUID().toString().replace("-","").substring(0,12);
        String destination=refresh==null?BrowserRules.safeName(stem+".ts",token):refresh.name();
        long seconds=plan.durationUs/1_000_000;
        review.content.addView(review.text(destination,15,theme.ink));
        review.content.addView(review.text(plan.uri.getHost()+" · "+(variant==null?I18n.t("Quality not declared"):hlsQuality(variant))
                +" · "+plan.segments.size()+I18n.t(" segments · ")+seconds+I18n.t(" sec"),13,theme.muted));
        String saveDetails=plan.captured?"Saves the MPEG-TS (.ts) video to Downloads."
                :"Saves the MPEG-TS (.ts) video to Downloads. Transfer limit: 128 MiB.";
        review.content.addView(review.text(saveDetails,13,theme.muted));
        review.action(I18n.t("Cancel"),false,false,null);
        review.action(refresh==null?I18n.t("Save .ts"):getString(R.string.browser_download_use_link),true,false,()->{
            if(!reviewablePage(context)||Build.VERSION.SDK_INT<29)return;
            if(refresh!=null){
                if(!BrowserDownloadService.watch(this,refresh)||!refresh.hls.refresh(plan,playback)){
                    hlsNotice(getString(R.string.browser_download_refresh_failed));return;
                }
                refreshDownloadId=null;
                showDownloadQueue();
                return;
            }
            startBrowserDownload(null,new BrowserHlsJob(getApplicationContext(),plan,destination,playback),context.page);
        });
        showHlsSheet(review);
    }

    private static String hlsQuality(BrowserHlsPlan.Variant variant){
        String size=variant.height>0?variant.width+" × "+variant.height:"Size not declared";
        return size+" · "+variant.bandwidth/1000.0+" kbps";
    }

    private static String hlsFilename(URI playlist){
        String path=playlist.getPath();
        return path.substring(path.lastIndexOf('/')+1);
    }

    private void hlsNotice(String text){
        Toast.makeText(this,text,Toast.LENGTH_LONG).show();
    }

    private void showHlsSheet(AppSheet sheet){
        hlsSheet=sheet;
        sheet.setOnDismissListener(d->{if(hlsSheet==sheet)closeHlsReview();});
        sheet.show();
    }

    private void closeHlsReview(){
        BrowserHlsJob.Request active=hlsInspection;hlsInspection=null;
        if(active!=null)active.cancel();
        AppSheet shown=hlsSheet;hlsSheet=null;
        if(shown!=null&&shown.isShowing())shown.dismiss();
    }

    private void pollHls(){
        main.removeCallbacks(hlsPoll);
        if(!foreground||!showingQueue||hlsRows==null)return;
        BrowserHlsJob job=hlsJob;
        if(job==null){hlsRows.setVisibility(View.GONE);return;}
        String key=System.identityHashCode(job)+":"+job.state();
        if(!key.equals(hlsRows.getTag())){
            hlsRows.setTag(key);hlsRows.removeAllViews();hlsRows.setVisibility(View.VISIBLE);
            hlsRows.addView(label("HLS video · MPEG-TS",theme.ink,15));
            hlsRows.addView(label(job.name,theme.ink,15));
            hlsStatus=label("",theme.muted,13);hlsRows.addView(hlsStatus);
            hlsProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            hlsProgress.setProgressTintList(ColorStateList.valueOf(theme.accent));
            hlsProgress.setMax(job.totalSegments());
            hlsRows.addView(hlsProgress,new LinearLayout.LayoutParams(-1,dp(5)));
            BrowserDownloadService.Job download=BrowserDownloadService.current();
            if(download!=null&&download.hls==job)addDownloadControls(hlsRows,download);
        }
        hlsStatus.setText(getResources().getQuantityString(R.plurals.browser_hls_queue_progress,job.totalSegments(),
                job.message(),job.completedSegments(),
                job.totalSegments(),Formatter.formatShortFileSize(this,job.bytes())));
        hlsProgress.setProgress(job.completedSegments());
        hlsProgress.setVisibility(job.finished()?View.GONE:View.VISIBLE);
        if(!job.finished())main.postDelayed(hlsPoll,400);
    }

    private void inspectMedia(PageContext context){
        if(!context.stillCurrent()||chromeSheetShowing())return;
        try{
            context.view.evaluateJavascript(BrowserMediaChoices.INSPECT_SCRIPT,evaluation->{
                if(!context.stillCurrent()||chromeSheetShowing())return;
                showMediaChoices(context,BrowserMediaChoices.parse(evaluation,context.page));
            });
        }catch(RuntimeException unavailable){
            if(context.stillCurrent())android.widget.Toast.makeText(this,
                    I18n.t("Couldn’t inspect this page for direct video files."),android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void showMediaChoices(PageContext context,List<BrowserMediaChoices.Choice> choices){
        AppSheet sheet=new AppSheet(this,"Video downloads");
        List<BrowserMediaEvidence.Row> captured=context.tab.mediaEvidence.rows(context.tab.mediaGeneration);
        URI frameOrigin=context.tab.mediaEvidence.activeOrigin(context.tab.mediaGeneration);
        BrowserDownloadProtocol.PlaybackContext playback=frameOrigin==null?null:
                new BrowserDownloadProtocol.PlaybackContext(frameOrigin,context.view.getSettings().getUserAgentString());
        if(captured.isEmpty()&&choices.isEmpty()){
            TextView note=sheet.text(I18n.t("No supported video files detected. Start playback and check again."),13,theme.muted);
            note.setPaddingRelative(dp(8),dp(4),dp(8),dp(12));sheet.content.addView(note);
        }
        Set<URI> activeVideoFiles=new HashSet<>();
        if(Build.VERSION.SDK_INT>=29&&playback!=null){
            for(BrowserMediaEvidence.Row row:captured){
                if(row.kind==BrowserMediaEvidence.Kind.DIRECT)activeVideoFiles.add(row.address);
            }
        }
        List<BrowserMediaChoices.Choice> declared=new ArrayList<>();
        for(BrowserMediaChoices.Choice choice:choices){
            if(!activeVideoFiles.contains(choice.url))declared.add(choice);
        }
        for(int i=0;i<captured.size();i++){
            BrowserMediaEvidence.Row item=captured.get(i);
            boolean hls=item.kind==BrowserMediaEvidence.Kind.HLS;
            String title=capturedMediaTitle(item);
            sheetRow(sheet,title,R.drawable.ic_video,GroupedSurface.position(i,captured.size()),false,()->{
                sheet.dismiss();
                if(!context.stillCurrent())return;
                if(hls){
                    if(Build.VERSION.SDK_INT>=29&&playback!=null&&BrowserHlsPlan.capturedAddress(item.address)!=null)
                        inspectHls(context,item.address,null,null,playback);
                    else hlsNotice(getString(R.string.browser_captured_unavailable));
                }else if(item.kind==BrowserMediaEvidence.Kind.DIRECT){
                    if(Build.VERSION.SDK_INT>=29&&playback!=null)confirmCapturedVideo(context,item,playback);
                    else hlsNotice(getString(R.string.browser_captured_unavailable));
                }else if(BrowserDownloadProtocol.direct(item.address.toASCIIString())!=null){
                    offer(item.address.toASCIIString(),null,"text/vtt",-1,context);
                }else hlsNotice(getString(R.string.browser_captured_unavailable));
            });
        }
        for(int i=0;i<declared.size();i++){
            BrowserMediaChoices.Choice choice=declared.get(i);
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);
            row.setPaddingRelative(dp(12),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(56));
            TextView filename=sheet.text(choice.label,15,theme.ink);
            filename.setTypeface(getResources().getFont(R.font.inter_medium));
            filename.setSingleLine();filename.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            String facts=mediaFormat(choice.mime)+" · "+(choice.quality.isEmpty()?"Quality not declared":choice.quality);
            if(!choice.url.getHost().equalsIgnoreCase(context.page.getHost()))facts+=" · "+choice.url.getHost();
            TextView details=sheet.text(facts,12,theme.muted);details.setMaxLines(2);
            details.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(filename);row.addView(details);
            filename.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            details.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.setContentDescription(choice.label+", "+facts);
            row.setFocusable(true);
            row.setOnClickListener(v->{
                sheet.dismiss();
                if(context.stillCurrent()&&BrowserDownloadProtocol.direct(choice.url.toASCIIString())!=null)
                    offer(choice.url.toASCIIString(),null,choice.mime,-1,context);
            });
            GroupedSurface.bind(row,theme,GroupedSurface.position(i,declared.size()),false);
            LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);spacing.bottomMargin=dp(2);
            sheet.content.addView(row,spacing);
        }
        if(Build.VERSION.SDK_INT>=29&&reviewablePage(context))
            sheetRow(sheet,"Check HLS playlists",R.drawable.ic_video,GroupedSurface.SINGLE,false,()->{
                sheet.dismiss();discoverHls(context);
            });
        sheet.action(I18n.t("Done"),false,false,null);
        mediaPicker=sheet;
        sheet.setOnDismissListener(d->{if(mediaPicker==sheet)mediaPicker=null;});
        sheet.show();
    }

    private String capturedMediaTitle(BrowserMediaEvidence.Row item){
        if(item.adaptive)return getString(R.string.browser_captured_adaptive);
        if(item.kind==BrowserMediaEvidence.Kind.HLS){
            return item.resolution.isEmpty()?getString(R.string.browser_captured_playlist)
                    :getString(R.string.browser_captured_quality,item.resolution);
        }
        if(item.kind==BrowserMediaEvidence.Kind.DIRECT){
            return item.label.isEmpty()?getString(R.string.browser_captured_mp4_quality,item.resolution)
                    :getString(R.string.browser_captured_mp4_duration,item.resolution,item.label);
        }
        String path=item.address.getPath();
        String label=item.label.isEmpty()?path.substring(path.lastIndexOf('/')+1):item.label;
        return label.isEmpty()?getString(R.string.browser_captured_subtitle_unnamed)
                :getString(R.string.browser_captured_subtitle,label);
    }

    private void confirmCapturedVideo(PageContext context,BrowserMediaEvidence.Row item,
            BrowserDownloadProtocol.PlaybackContext playback){
        String path=item.address.getPath();
        String token=UUID.randomUUID().toString().replace("-","").substring(0,12);
        String name=BrowserRules.safeName(path.substring(path.lastIndexOf('/')+1),token);
        BrowserDownloadService.Job refresh=refreshJob(false);
        AppSheet sheet=new AppSheet(this,getString(refresh==null?R.string.browser_captured_save_mp4:R.string.browser_download_use_link));
        sheet.content.addView(sheet.text(capturedMediaTitle(item),15,theme.ink));
        sheet.content.addView(sheet.text(name,13,theme.muted));
        sheet.action(I18n.t("Cancel"),false,false,null);
        sheet.action(getString(refresh==null?R.string.browser_captured_save_action:R.string.browser_download_use_link),true,false,()->{
            if(context.stillCurrent())startDirect(item.address,name,playback);
        });
        showApproval(sheet);
    }

    private static String mediaFormat(String mime){
        switch(mime){
            case "video/mp4":return "MP4";
            case "video/webm":return "WebM";
            case "video/ogg":return "Ogg";
            case "video/x-m4v":return "M4V";
            case "video/quicktime":return "MOV";
            default:return "Video";
        }
    }

    private void addLink(){
        if(approval!=null)return;
        AppSheet sheet=new AppSheet(this,"Add a download link");
        EditText link=new EditText(this);link.setSingleLine();link.setHint("https://");
        link.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI
                |InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        link.setSaveEnabled(false);link.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if(Build.VERSION.SDK_INT>=30)link.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        link.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        link.setTypeface(getResources().getFont(R.font.inter));link.setTextSize(15);
        link.setTextColor(theme.ink);link.setHintTextColor(theme.muted);
        link.setPaddingRelative(dp(12),0,dp(12),0);
        link.setBackground(theme.searchFieldBackground(dp(18),dp(1)));
        sheet.content.addView(link,new LinearLayout.LayoutParams(-1,dp(52)));
        sheet.action(I18n.t("Cancel"),false,false,null);
        sheet.action(I18n.t("Review"),true,false,null).setOnClickListener(v->{
            String raw=link.getText().toString().trim();
            if(BrowserRules.https(raw)==null){link.setError(I18n.t("Use a direct HTTPS link."));return;}
            approval=null;sheet.dismiss();offer(raw,null,null,-1);
        });
        showApproval(sheet);
    }

    private void showApproval(AppSheet sheet){
        leaveWebFullscreen(true,false);showControls();
        approval=sheet;
        sheet.setOnDismissListener(d->{if(approval==sheet)approval=null;});
        sheet.show();
    }

    private void offer(String raw,String disposition,String mime,long length){
        offer(raw,disposition,mime,length,null);
    }

    private void offer(String raw,String disposition,String mime,long length,PageContext requiredPage){
        if(requiredPage!=null&&!requiredPage.stillCurrent())return;
        if(!foreground||isFinishing()||approval!=null)return;
        URI uri=BrowserRules.https(raw);
        if(uri==null){message("Only direct, public HTTPS downloads are supported.");return;}
        String basis;
        try{basis=URLUtil.guessFileName(uri.toASCIIString(),
                disposition!=null&&disposition.length()<=1024?disposition:null,
                mime!=null&&mime.length()<=128?mime:null);}
        catch(RuntimeException invalid){basis="download";}
        String name=BrowserRules.safeName(basis,UUID.randomUUID().toString().replace("-","").substring(0,12));
        String location=Build.VERSION.SDK_INT>=29?"Downloads":"Anything’s Downloads folder";
        boolean eligible=Build.VERSION.SDK_INT>=29&&BrowserDownloadProtocol.direct(raw)!=null
                &&length<=BrowserDownloadProtocol.MAX_BYTES;
        if(requiredPage!=null&&!eligible)return;
        AppSheet sheet=new AppSheet(this,"Download file?");
        TextView file=sheet.text(name,15,theme.ink);
        file.setTypeface(getResources().getFont(R.font.inter_medium));
        file.setMaxLines(2);file.setEllipsize(TextUtils.TruncateAt.END);
        sheet.content.addView(file);
        String detail="From "+uri.getHost()+"\nSave to "+location
                +(length>0?" · "+Formatter.formatShortFileSize(this,length):"")
                +"\n\nNeither option opens or installs the file."
                +(eligible?"\n\nDirect: up to 128 MiB. Pause requires server support."
                :"\n\nDirect pause-and-resume is not available for this link or Android version.");
        TextView info=sheet.text(detail,13,theme.muted);info.setPadding(0,dp(8),0,dp(12));
        sheet.content.addView(info);
        sheet.action(I18n.t("Cancel"),false,false,null);
        if(eligible){
            if(requiredPage==null)sheetRow(sheet,"Android download",R.drawable.ic_archive,GroupedSurface.SINGLE,false,()->{
                sheet.dismiss();enqueue(uri,name);
            });
            sheet.action(I18n.t("Direct download"),true,false,()->{
                if(requiredPage==null||requiredPage.stillCurrent())startDirect(uri,name);
                else android.widget.Toast.makeText(this,I18n.t("Page changed. Reopen Video downloads."),
                        android.widget.Toast.LENGTH_SHORT).show();
            });
        }else sheet.action(I18n.t("Android download"),true,false,()->enqueue(uri,name));
        showApproval(sheet);
    }

    private void startDirect(URI uri,String name){
        startDirect(uri,name,null);
    }

    private void startDirect(URI uri,String name,BrowserDownloadProtocol.PlaybackContext playback){
        if(!foreground||Build.VERSION.SDK_INT<29)return;
        BrowserDownloadService.Job refresh=refreshJob(false);
        if(refresh!=null){
            useRefreshedDirect(refresh,uri,playback);
            return;
        }
        PageContext page=currentPage();
        startBrowserDownload(new BrowserDirectDownload(getApplicationContext(),uri,name,playback),null,page==null?null:page.page);
    }

    private void startBrowserDownload(BrowserDirectDownload file,BrowserHlsJob hls,URI sourcePage){
        BrowserDownloadService.Job job=BrowserDownloadService.current();
        if(job!=null&&!job.finished()){
            hlsNotice("Finish or cancel the active download first.");
            return;
        }
        if(!BrowserDownloadService.start(this,file,hls,sourcePage)){
            hlsNotice(getString(R.string.browser_download_service_failed));
            return;
        }
        refreshDownloadId=null;
        showDownloadQueue();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            android.content.SharedPreferences options=getSharedPreferences("browser-download-options",MODE_PRIVATE);
            if(!options.getBoolean("notificationPermissionRequested",false)){
                options.edit().putBoolean("notificationPermissionRequested",true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},71);
            }
        }
    }

    private void syncDownloadJobs(){
        BrowserDownloadService.Job job=BrowserDownloadService.current();
        direct=job==null?null:job.direct;
        hlsJob=job==null?null:job.hls;
    }

    private void showDownloadQueue(){
        syncDownloadJobs();
        setQueue(true);
    }

    private void addDownloadControls(LinearLayout container,BrowserDownloadService.Job job){
        LinearLayout buttons=new LinearLayout(this);
        if(job.pausable())addDownloadControl(buttons,R.string.browser_download_pause,()->BrowserDownloadService.pause(this,job));
        if(job.paused())addDownloadControl(buttons,R.string.browser_download_resume,()->BrowserDownloadService.resume(this,job));
        if(job.refreshable())addDownloadControl(buttons,R.string.browser_download_refresh,()->beginDownloadRefresh(job));
        if(job.cancellable())addDownloadControl(buttons,R.string.browser_download_cancel,()->BrowserDownloadService.cancel(this,job));
        if(buttons.getChildCount()>0)container.addView(buttons);
    }

    private void addDownloadControl(LinearLayout buttons,int label,Runnable action){
        buttons.addView(button(getString(label),v->action.run()),new LinearLayout.LayoutParams(0,dp(48),1));
    }

    private BrowserDownloadService.Job refreshJob(boolean hls){
        BrowserDownloadService.Job job=BrowserDownloadService.current();
        return job!=null&&job.id.equals(refreshDownloadId)&&job.paused()&&(job.hls!=null)==hls?job:null;
    }

    private void beginDownloadRefresh(BrowserDownloadService.Job job){
        if(job!=BrowserDownloadService.current()||!job.refreshable())return;
        refreshDownloadId=job.id;
        if(job.direct!=null&&job.direct.acceptsManualRefresh()){
            showRefreshAddress(job);
            return;
        }
        navigate(job.sourcePage);
        hlsNotice(getString(R.string.browser_download_refresh_prompt));
    }

    private void showRefreshAddress(BrowserDownloadService.Job job){
        AppSheet sheet=new AppSheet(this,getString(R.string.browser_download_refresh));
        EditText address=new EditText(this);
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("https://");
        address.setSaveEnabled(false);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if(Build.VERSION.SDK_INT>=30)address.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        sheet.content.addView(address,new LinearLayout.LayoutParams(-1,dp(52)));
        sheet.action(I18n.t("Cancel"),false,false,null);
        sheet.action(getString(R.string.browser_download_use_link),true,false,null).setOnClickListener(v->{
            URI replacement=BrowserDownloadProtocol.direct(address.getText().toString().trim());
            if(replacement==null){address.setError(I18n.t("Use a direct HTTPS link."));return;}
            sheet.dismiss();
            useRefreshedDirect(job,replacement,null);
        });
        showApproval(sheet);
    }

    private void useRefreshedDirect(BrowserDownloadService.Job job,URI replacement,BrowserDownloadProtocol.PlaybackContext playback){
        if(!BrowserDownloadService.watch(this,job)||!job.direct.refresh(replacement,playback)){
            hlsNotice(getString(R.string.browser_download_refresh_failed));
            return;
        }
        refreshDownloadId=null;
        showDownloadQueue();
    }

    private void pollDirect(){
        main.removeCallbacks(directPoll);
        if(!foreground||!showingQueue||directRows==null)return;
        if(direct==null){directRows.setVisibility(View.GONE);return;}
        BrowserDirectDownload.State state=direct.state();
        boolean pausable=direct.pauseAvailable();
        long total=direct.total(),done=direct.received();
        String display=direct.message()+(total>=0?" · "+Formatter.formatShortFileSize(this,done)
                +" / "+Formatter.formatShortFileSize(this,total):"");
        String fingerprint=System.identityHashCode(direct)+":"+state+":"+pausable;
        if(!fingerprint.equals(directRows.getTag())){
            directRows.setTag(fingerprint);directRows.removeAllViews();directRows.setVisibility(View.VISIBLE);
            TextView directTitle=label("Direct download",theme.ink,15);
            directTitle.setTypeface(getResources().getFont(R.font.inter_medium));
            directRows.addView(directTitle);
            TextView title=label(direct.name,theme.ink,16);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            directRows.addView(title);
            directStatus=label("",theme.muted,13);directRows.addView(directStatus);
            directProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            directProgress.setProgressTintList(ColorStateList.valueOf(theme.accent));
            directRows.addView(directProgress,new LinearLayout.LayoutParams(-1,dp(5)));
            BrowserDownloadService.Job download=BrowserDownloadService.current();
            if(download!=null&&download.direct==direct)addDownloadControls(directRows,download);
        }
        directStatus.setText(display);
        directProgress.setIndeterminate(total<0);
        if(total>=0)directProgress.setProgress(total==0?(direct.finished()?100:0):(int)Math.min(100,done*100/total));
        directProgress.setVisibility(direct.finished()?View.GONE:View.VISIBLE);
        if(!direct.finished())main.postDelayed(directPoll,400);
    }
    private TextView directStatus;
    private ProgressBar directProgress;

    private void enqueue(URI uri,String name){
        // Android's DownloadProvider enforces this app's cleartext policy on redirects.
        // Do not export browser cookies, Authorization, Referer or other page-supplied headers.
        try{
            DownloadManager manager=getSystemService(DownloadManager.class);
            if(manager==null||!hasHttpsOnlyPolicy())throw new IllegalStateException("Download service unavailable");
            DownloadManager.Request request=new DownloadManager.Request(Uri.parse(uri.toASCIIString()))
                    .setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            if(Build.VERSION.SDK_INT>=29)request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
            else request.setDestinationInExternalFilesDir(this,Environment.DIRECTORY_DOWNLOADS,name);
            manager.enqueue(request);
            setQueue(true);
        }catch(RuntimeException unavailable){message("Android couldn't queue the download. Check that storage is available.");}
    }

    private static boolean hasHttpsOnlyPolicy(){
        return !android.security.NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted();
    }

    private void setQueue(boolean enabled){
        leaveWebFullscreen(true,false);closeFind();showControls();
        if(showingQueue!=enabled){closeHlsReview();chromeGeneration++;}
        showingQueue=enabled;queue.setVisibility(enabled?View.VISIBLE:View.GONE);
        progress.setVisibility(View.GONE);
        if(web!=null){web.setVisibility(enabled?View.GONE:View.VISIBLE);if(enabled)web.onPause();else web.onResume();}
        main.removeCallbacks(poll);main.removeCallbacks(directPoll);main.removeCallbacks(hlsPoll);
        if(enabled){message("");if(directRows==null)renderQueue(lastQueue);refreshDownloads();pollDirect();pollHls();}
        else message(active.notice);
        refreshBrowserBack();
        refreshCapturedMedia();
    }

    private void refreshDownloads(){
        main.removeCallbacks(poll);
        if(!foreground||!showingQueue||queryRunning)return;
        queryRunning=true;
        worker.execute(()->{
            List<Download> values=null;
            try{values=readQueue();}catch(RuntimeException unavailable){/* UI reports unavailable. */}
            List<Download> result=values;
            main.post(()->{
                queryRunning=false;
                if(!foreground||!showingQueue)return;
                renderQueue(result);
                main.postDelayed(poll,1600);
            });
        });
    }

    private List<Download> readQueue(){
        DownloadManager manager=getSystemService(DownloadManager.class);
        if(manager==null)return null;
        List<Download> values=new ArrayList<>(24);
        try(Cursor c=manager.query(new DownloadManager.Query())){
            if(c==null)return null;
            int title=c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE), status=c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS),
                    reason=c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON),
                    done=c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                    total=c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
            // DownloadManager.query is scoped by Android to this caller's own jobs.
            while(values.size()<24&&!Thread.currentThread().isInterrupted()&&c.moveToNext())
                values.add(new Download(c.getString(title),c.getInt(status),c.getInt(reason),c.getLong(done),c.getLong(total)));
        }
        return values;
    }

    private void renderQueue(List<Download> values){
        if(java.util.Objects.equals(lastQueue,values)&&rows.getChildCount()>0)return;
        lastQueue=values;
        rows.removeAllViews();
        LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView header=label("Downloads",theme.ink,18);
        header.setTypeface(getResources().getFont(R.font.inter_medium));
        heading.addView(header,new LinearLayout.LayoutParams(0,dp(48),1));
        Button add=button("Add link",v->addLink());promote(add);
        heading.addView(add,new LinearLayout.LayoutParams(-2,dp(48)));
        LinearLayout.LayoutParams headSpace=new LinearLayout.LayoutParams(-1,-2);headSpace.bottomMargin=dp(10);
        rows.addView(heading,headSpace);
        directRows=new LinearLayout(this);directRows.setOrientation(LinearLayout.VERTICAL);
        directRows.setPadding(0,0,0,dp(12));rows.addView(directRows);
        hlsRows=new LinearLayout(this);hlsRows.setOrientation(LinearLayout.VERTICAL);
        hlsRows.setPadding(0,0,0,dp(12));rows.addView(hlsRows);
        pollDirect();pollHls();
        Button system=button("Open Android downloads",v->{
            try{startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));}
            catch(RuntimeException unavailable){message("This device doesn't have a system Downloads screen.");}
        });
        GroupedSurface.bind(system,theme,GroupedSurface.SINGLE,false);
        rows.addView(system,new LinearLayout.LayoutParams(-1,dp(48)));
        if(values==null||values.isEmpty()){
            TextView empty=label(values==null?"The download queue is unavailable."
                    :"No downloads yet. Add a link here or choose a download on a web page.",theme.muted,14);
            empty.setPaddingRelative(dp(12),dp(12),dp(12),dp(12));
            rows.addView(empty);
            return;
        }
        for(int i=0;i<values.size();i++){
            Download row=values.get(i);
            LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
            card.setPaddingRelative(dp(12),dp(8),dp(12),dp(8));
            GroupedSurface.bind(card,theme,GroupedSurface.position(i,values.size()),false);
            LinearLayout.LayoutParams cardSpace=new LinearLayout.LayoutParams(-1,-2);
            cardSpace.topMargin=dp(i==0?10:2);
            rows.addView(card,cardSpace);
            TextView name=label(row.name,theme.ink,16);
            name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            name.setTypeface(getResources().getFont(R.font.inter_medium));
            name.setPadding(0,0,0,dp(3));card.addView(name);
            String sized=row.done>=0?Formatter.formatShortFileSize(this,row.done):"";
            if(row.total>0)sized+=(sized.isEmpty()?"":" / ")+Formatter.formatShortFileSize(this,row.total);
            TextView state=label(status(row.status,row.reason)+(sized.isEmpty()?"":" · "+sized),theme.muted,13);
            card.addView(state);
            if(row.status==DownloadManager.STATUS_RUNNING&&row.total>0){
                ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                bar.setProgressTintList(ColorStateList.valueOf(theme.accent));
                bar.setProgress((int)Math.max(0,Math.min(100,100.0*row.done/row.total)));
                card.addView(bar,new LinearLayout.LayoutParams(-1,dp(4)));
            }
        }
    }

    private List<Download> lastQueue;
    private static final class Download {
        final String name;final int status,reason;final long done,total;
        Download(String name,int status,int reason,long done,long total){
            this.name=name==null?"Download":name;this.status=status;this.reason=reason;this.done=done;this.total=total;
        }
        @Override public boolean equals(Object o){
            if(!(o instanceof Download))return false;
            Download other=(Download)o;return status==other.status&&reason==other.reason&&done==other.done
                    &&total==other.total&&name.equals(other.name);
        }
        @Override public int hashCode(){return java.util.Objects.hash(name,status,reason,done,total);}
    }
    private static String status(int value,int reason){
        switch(value){
            case DownloadManager.STATUS_PENDING:return "Queued";
            case DownloadManager.STATUS_RUNNING:return "Downloading";
            case DownloadManager.STATUS_SUCCESSFUL:return "Complete";
            case DownloadManager.STATUS_PAUSED:
                switch(reason){
                    case DownloadManager.PAUSED_WAITING_FOR_NETWORK:return "Waiting for a connection";
                    case DownloadManager.PAUSED_WAITING_TO_RETRY:return "Android will retry";
                    case DownloadManager.PAUSED_QUEUED_FOR_WIFI:return "Waiting for Wi-Fi";
                    default:return "Waiting on Android";
                }
            case DownloadManager.STATUS_FAILED:
                switch(reason){
                    case DownloadManager.ERROR_INSUFFICIENT_SPACE:return "Not enough storage";
                    case DownloadManager.ERROR_DEVICE_NOT_FOUND:return "Storage unavailable";
                    case DownloadManager.ERROR_CANNOT_RESUME:return "Android couldn't resume";
                    case DownloadManager.ERROR_FILE_ALREADY_EXISTS:return "A file with this name already exists";
                    default:return reason>=400&&reason<=599?"Server declined (HTTP "+reason+")":"Download failed";
                }
            default:return "Status unavailable";
        }
    }

    @Override protected void onSaveInstanceState(Bundle state){
        state.putBoolean("queue",showingQueue);
        // No URL, title, tab history, or typed draft is persisted or silently reopened.
        boolean hadPage=false;for(BrowserTab tab:sessions)hadPage|=!tab.loadedAddress.isEmpty();
        state.putBoolean("hadPage",hadPage);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume(){
        super.onResume();foreground=true;
        syncDownloadJobs();
        handleDownloadIntent();
        if(web!=null&&!showingQueue)web.onResume();
        if(showingQueue){refreshDownloads();pollDirect();pollHls();}
    }

    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        if(foreground)handleDownloadIntent();
    }

    private void handleDownloadIntent(){
        Intent intent=getIntent();
        if(intent==null)return;
        String action=intent.getAction();
        boolean refresh=BrowserDownloadService.REFRESH.equals(action);
        if(!refresh&&!BrowserDownloadService.OPEN.equals(action))return;
        BrowserDownloadService.Job job=BrowserDownloadService.current();
        String id=intent.getStringExtra(BrowserDownloadService.JOB_ID);
        setIntent(new Intent(this,BrowserActivity.class));
        if(job==null||!job.id.equals(id)){
            message(getString(R.string.browser_download_unavailable));
            return;
        }
        if(refresh)beginDownloadRefresh(job);
        else showDownloadQueue();
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused&&fullscreenGesture!=null)fullscreenGesture.cancel();
        if(focused&&fullscreenConsent!=null&&fullscreenConsent.accepted)completeFullscreenConsent(fullscreenConsent);
    }

    @Override protected void onPause(){
        leaveWebFullscreen(true,false);closeFind();showControls();
        closeHlsReview();
        chromeGeneration++;foreground=false;main.removeCallbacks(poll);main.removeCallbacks(directPoll);main.removeCallbacks(hlsPoll);
        if(web!=null)web.onPause();
        if(approval!=null)approval.dismiss();
        if(tabPicker!=null)tabPicker.dismiss();
        if(pagePicker!=null)pagePicker.dismiss();
        if(bookmarkPicker!=null)bookmarkPicker.dismiss();
        if(linkPicker!=null)linkPicker.dismiss();
        if(mediaPicker!=null)mediaPicker.dismiss();
        if(historyPicker!=null)historyPicker.dismiss();
        super.onPause();
    }

    private boolean hasBrowserBack(){
        return fullscreen!=null || fullscreenConsent!=null || fullscreenAssistShown() || findPage!=null || showingQueue || (web!=null && web.canGoBack());
    }

    private boolean handleBrowserBack(){
        if(fullscreen!=null){leaveWebFullscreen(true,true);return true;}
        if(fullscreenConsent!=null||fullscreenAssistShown()){leaveWebFullscreen(true,false);return true;}
        if(findPage!=null){closeFind();return true;}
        if(showingQueue){setQueue(false);return true;}
        if(web!=null&&web.canGoBack()){leaveAddress();beginNavigation(active);web.goBack();return true;}
        return false;
    }

    private void refreshBrowserBack(){
        if(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)return;
        if(!hasBrowserBack()){ clearBrowserBack();return; }
        if(browserBack==null){
            browserBack=()->{if(!handleBrowserBack())finish();};
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,browserBack);
        }
    }

    private void clearBrowserBack(){
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && browserBack!=null){
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(browserBack);
            browserBack=null;
        }
    }

    @Override public boolean onKeyDown(int keyCode,KeyEvent event){
        if(fullscreen!=null&&keyCode==KeyEvent.KEYCODE_ESCAPE){leaveWebFullscreen(true,true);return true;}
        if(fullscreen!=null&&event.isCtrlPressed()&&(keyCode==KeyEvent.KEYCODE_L||keyCode==KeyEvent.KEYCODE_F))return true;
        if(event.isCtrlPressed()&&keyCode==KeyEvent.KEYCODE_L){closeFind();showControls();address.requestFocus();return true;}
        if(event.isCtrlPressed()&&keyCode==KeyEvent.KEYCODE_F){
            PageContext page=currentPage();if(page!=null){openFind(page);return true;}
        }
        if(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                && keyCode==KeyEvent.KEYCODE_BACK && hasBrowserBack()){
            event.startTracking();
            return true;
        }
        return super.onKeyDown(keyCode,event);
    }

    @Override public boolean onKeyUp(int keyCode,KeyEvent event){
        if(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && keyCode==KeyEvent.KEYCODE_BACK
                && event.isTracking() && !event.isCanceled() && handleBrowserBack()) return true;
        return super.onKeyUp(keyCode,event);
    }

    @Override protected void onDestroy(){
        leaveWebFullscreen(true,false);closeFind();
        if(accessibility!=null&&chromeAccessibility!=null)
            accessibility.removeTouchExplorationStateChangeListener(chromeAccessibility);
        foreground=false;
        if(approval!=null)approval.dismiss();
        if(main!=null)main.removeCallbacksAndMessages(null);
        closeHlsReview();
        if(tabPicker!=null)tabPicker.dismiss();
        if(pagePicker!=null)pagePicker.dismiss();
        if(bookmarkPicker!=null)bookmarkPicker.dismiss();
        if(linkPicker!=null)linkPicker.dismiss();
        if(mediaPicker!=null)mediaPicker.dismiss();
        if(historyPicker!=null)historyPicker.dismiss();
        worker.shutdownNow();
        mediaWorker.shutdownNow();
        mediaProbeWorker.shutdownNow();
        for(BrowserTab tab:sessions)destroyWeb(tab);
        sessions.clear();closedTabs.clear();clearBrowserBack();super.onDestroy();
    }

    private void destroyWeb(BrowserTab tab){
        if(fullscreen!=null&&fullscreen.page.tab==tab||fullscreenConsent!=null&&fullscreenConsent.page.tab==tab)
            leaveWebFullscreen(true,false);
        WebView view=tab.view;tab.view=null;
        tab.mediaCaptureEnabled=false;
        tab.mediaNavigationPrepared=false;
        resetMediaCapture(tab);
        if(active==tab)web=null;
        if(view==null)return;
        if(view.getParent() instanceof ViewGroup)((ViewGroup)view.getParent()).removeView(view);
        try{view.setDownloadListener(null);view.stopLoading();}catch(RuntimeException dead){/* Renderer gone. */}
        view.destroy();
        if(active==tab){refreshBrowserBack();progress.setVisibility(View.GONE);}
    }

    private void message(String message){
        if(notice==null)return;
        notice.setText(message);notice.setVisibility(message.isEmpty()?View.GONE:View.VISIBLE);
        if(!message.isEmpty())showControls();
    }

    private ColorStateList actionInk(){
        return new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[0]},
                new int[]{theme.muted,theme.ink});
    }

    private Button button(String label,View.OnClickListener click){
        Button v=new Button(this,null,android.R.attr.borderlessButtonStyle);
        v.setText(label);v.setAllCaps(false);v.setTextColor(actionInk());v.setTextSize(13);
        v.setTypeface(getResources().getFont(R.font.inter_medium));v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
        v.setStateListAnimator(null);v.setMinWidth(0);v.setMinimumWidth(0);v.setMinHeight(dp(48));v.setMinimumHeight(dp(48));
        v.setPaddingRelative(dp(8),0,dp(8),0);v.setOnClickListener(click);
        return v;
    }

    private void promote(Button button){
        button.setTextColor(theme.primaryInk());
        button.setPaddingRelative(dp(16),0,dp(16),0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.line),theme.primaryAction(dp(24)),null));
    }

    private ImageButton iconButton(String description,int glyph,boolean primary,View.OnClickListener click){
        ImageButton v=new ImageButton(this,null,android.R.attr.borderlessButtonStyle);
        v.setImageResource(glyph);v.setContentDescription(description);v.setTooltipText(description);
        int tint=primary?theme.primaryInk():theme.muted;
        v.setImageTintList(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[0]},
                new int[]{(tint&0x00ffffff)|0x66000000,tint}));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.line),
                primary?theme.primaryAction(dp(24)):null,AppSheet.shape(Color.WHITE,dp(24))));
        v.setPadding(dp(13),dp(13),dp(13),dp(13));v.setOnClickListener(click);
        return v;
    }

    private TextView label(String title,int color,int size){
        TextView view=new TextView(this);view.setText(title);view.setTextColor(color);view.setTextSize(size);
        view.setTypeface(getResources().getFont(R.font.inter));return view;
    }

    private int dp(int size){return Math.round(getResources().getDisplayMetrics().density*size);}
}
