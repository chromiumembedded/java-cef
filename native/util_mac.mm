// Copyright (c) 2013 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#import "util_mac.h"
#import "util.h"

#import <Cocoa/Cocoa.h>
#import <Foundation/NSLock.h>
#import <QuartzCore/QuartzCore.h>
#import <jni.h>
#include <objc/runtime.h>

#include <memory>

#include "include/base/cef_callback.h"
#include "include/cef_app.h"
#include "include/cef_application_mac.h"
#include "include/cef_browser.h"
#include "include/cef_path_util.h"

#include "client_app.h"
#include "client_handler.h"
#include "context.h"
#include "critical_wait.h"
#include "jni_util.h"
#include "render_handler.h"
#include "temp_window.h"
#include "window_handler.h"

namespace {

bool IsMouseEventOverView(NSEvent* event, NSView* view) {
  NSWindow* window = [event window];
  if (!window || window != [view window])
    return false;

  const NSPoint point = [view convertPoint:[event locationInWindow]
                                  fromView:nil];
  // Constrain the local hit test to both the view bounds and ancestor clipping.
  const NSRect hit_rect = NSIntersectionRect([view bounds], [view visibleRect]);
  return [view mouse:point inRect:hit_rect];
}

static std::set<CefWindowHandle> g_browsers_;
static CriticalLock g_browsers_lock_;
id g_mouse_monitor_ = nil;
static CefRefPtr<ClientApp> g_client_app_ = nullptr;
bool g_shutting_down_ = false;         // Accessed only on AppKit.
bool g_displaying_awt_layer_ = false;  // Accessed only on AppKit.
bool g_handling_send_event = false;

}  // namespace

// Used for passing data to/from ClientHandler initialize:.
@interface InitializeParams : NSObject {
 @public
  CefMainArgs args_;
  CefSettings settings_;
  CefRefPtr<ClientApp> application_;
  bool result_;
}
@end
@implementation InitializeParams
@end

// Used for passing data to/from ClientHandler setVisiblity:.
@interface SetVisibilityParams : NSObject {
 @public
  CefWindowHandle handle_;
  bool isVisible_;
}
@end
@implementation SetVisibilityParams
@end

// Obj-C Wrapper Class to be called by "performSelectorOnMainThread".
@interface CefHandler : NSObject {
}

+ (void)initialize:(InitializeParams*)params;
+ (void)shutdown;
+ (void)doMessageLoopWork;
+ (void)setVisibility:(SetVisibilityParams*)params;
+ (void)displayDuringLiveResize:(NSNotification*)notification;

@end  // interface CefHandler

// Java provides an NSApplicationAWT implementation that we can't access or
// override directly. Therefore add the necessary CefAppProtocol
// functionality to NSApplication using categories and swizzling.
@interface NSApplication (JCEFApplication) <CefAppProtocol>

+ (void)installJcefMouseMonitor;
- (BOOL)isHandlingSendEvent;
- (void)setHandlingSendEvent:(BOOL)handlingSendEvent;
- (void)_swizzled_sendEvent:(NSEvent*)event;
- (void)_swizzled_terminate:(id)sender;

@end

@implementation NSApplication (JCEFApplication)

// This selector is called very early during the application initialization.
+ (void)load {
  // Swap NSApplication::sendEvent with _swizzled_sendEvent.
  Method original = class_getInstanceMethod(self, @selector(sendEvent));
  Method swizzled =
      class_getInstanceMethod(self, @selector(_swizzled_sendEvent));
  method_exchangeImplementations(original, swizzled);

  Method originalTerm = class_getInstanceMethod(self, @selector(terminate:));
  Method swizzledTerm =
      class_getInstanceMethod(self, @selector(_swizzled_terminate:));
  method_exchangeImplementations(originalTerm, swizzledTerm);
}

+ (void)installJcefMouseMonitor {
  ASSERT([NSThread isMainThread]);
  if (g_mouse_monitor_ || g_shutting_down_)
    return;
  g_mouse_monitor_ = [NSEvent
      addLocalMonitorForEventsMatchingMask:(NSEventMaskLeftMouseDown |
                                            NSEventMaskLeftMouseUp |
                                            NSEventMaskLeftMouseDragged |
                                            NSEventMaskRightMouseDown |
                                            NSEventMaskRightMouseUp |
                                            NSEventMaskRightMouseDragged |
                                            NSEventMaskOtherMouseDown |
                                            NSEventMaskOtherMouseUp |
                                            NSEventMaskOtherMouseDragged |
                                            NSEventMaskScrollWheel |
                                            NSEventMaskMouseMoved |
                                            NSEventMaskMouseEntered |
                                            NSEventMaskMouseExited)
                                   handler:^(NSEvent* evt) {
                                     // Get corresponding CefWindowHandle of
                                     // Java-Canvas
                                     NSView* browser = nullptr;
                                     g_browsers_lock_.Lock();
                                     if (g_browsers_.empty()) {
                                       g_browsers_lock_.Unlock();
                                       return evt;
                                     }
                                     std::set<CefWindowHandle> browsers =
                                         g_browsers_;
                                     g_browsers_lock_.Unlock();

                                     std::set<CefWindowHandle>::iterator it;
                                     for (it = browsers.begin();
                                          it != browsers.end(); ++it) {
                                       NSView* wh =
                                           CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(
                                               *it);
                                       if (IsMouseEventOverView(evt, wh)) {
                                         browser = wh;
                                         break;
                                       }
                                     }

                                     if (!browser)
                                       return evt;

                                     // Forward mouse event to browsers parent
                                     // (JCEF UI)
                                     switch ([evt type]) {
                                       case NSEventTypeLeftMouseDown:
                                       case NSEventTypeOtherMouseDown:
                                       case NSEventTypeRightMouseDown:
                                         [[browser superview] mouseDown:evt];
                                         return evt;

                                       case NSEventTypeLeftMouseUp:
                                       case NSEventTypeOtherMouseUp:
                                       case NSEventTypeRightMouseUp:
                                         [[browser superview] mouseUp:evt];
                                         return evt;

                                       case NSEventTypeLeftMouseDragged:
                                       case NSEventTypeOtherMouseDragged:
                                       case NSEventTypeRightMouseDragged:
                                         [[browser superview] mouseDragged:evt];
                                         return evt;

                                       case NSEventTypeMouseMoved:
                                         [[browser superview] mouseMoved:evt];
                                         return evt;

                                       case NSEventTypeMouseEntered:
                                         [[browser superview] mouseEntered:evt];
                                         return evt;

                                       case NSEventTypeMouseExited:
                                         [[browser superview] mouseExited:evt];
                                         return evt;

                                       case NSEventTypeScrollWheel:
                                         [[browser superview] scrollWheel:evt];
                                         return evt;

                                       default:
                                         return evt;
                                     }
                                   }];
  [[NSNotificationCenter defaultCenter]
      addObserver:[CefHandler class]
         selector:@selector(displayDuringLiveResize:)
             name:NSWindowDidResizeNotification
           object:nil];
}

- (BOOL)isHandlingSendEvent {
  return g_handling_send_event;
}

- (void)setHandlingSendEvent:(BOOL)handlingSendEvent {
  g_handling_send_event = handlingSendEvent;
}

- (void)_swizzled_sendEvent:(NSEvent*)event {
  CefScopedSendingEvent sendingEventScoper;
  // Calls NSApplication::sendEvent due to the swizzling.
  [self _swizzled_sendEvent:event];
}

// This method will be called via Cmd+Q.
- (void)_swizzled_terminate:(id)sender {
  bool continueTerminate = true;

  if (g_client_app_.get()) {
    // Call CefApp.handleBeforeTerminate() in Java. Will result in a call
    // to CefShutdownOnMainThread() via CefApp.shutdown().
    continueTerminate = !g_client_app_->HandleTerminate();
  }

  if (continueTerminate)
    [[CefHandler class] shutdown];
}

@end

@implementation CefHandler

// |params| will be released by the caller.
+ (void)initialize:(InitializeParams*)params {
  g_client_app_ = params->application_;
  params->result_ = CefInitialize(params->args_, params->settings_,
                                  g_client_app_.get(), nullptr);
}

+ (void)shutdown {
  if (g_shutting_down_)
    return;
  g_shutting_down_ = true;

  // Pump CefDoMessageLoopWork a few times before shutting down.
  for (int i = 0; i < 10; ++i)
    CefDoMessageLoopWork();

  // Release the temporary AppKit window on the UI thread while CEF is loaded.
  Context::GetInstance()->OnContextShutdown();
  CefShutdown();
  g_client_app_ = nullptr;

  if (g_mouse_monitor_) {
    [NSEvent removeMonitor:g_mouse_monitor_];
    g_mouse_monitor_ = nil;
  }
  [[NSNotificationCenter defaultCenter]
      removeObserver:[CefHandler class]
                name:NSWindowDidResizeNotification
              object:nil];
}

+ (void)doMessageLoopWork {
  if (!g_shutting_down_)
    CefDoMessageLoopWork();
}

+ (void)setVisibility:(SetVisibilityParams*)params {
  // The browser may close before this asynchronous callback reaches AppKit.
  g_browsers_lock_.Lock();
  bool browser_exists = g_browsers_.count(params->handle_) > 0;
  g_browsers_lock_.Unlock();
  if (g_client_app_ && browser_exists) {
    NSView* wh = CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(params->handle_);
    bool isHidden = [wh isHidden];
    if (isHidden == params->isVisible_) {
      [wh setHidden:!params->isVisible_];
      [wh needsDisplay];
      [[wh superview] display];
    }
  }
  [params release];
}

+ (void)displayDuringLiveResize:(NSNotification*)notification {
  ASSERT([NSThread isMainThread]);
  NSWindow* window = [notification object];
  if (g_shutting_down_ || g_displaying_awt_layer_ || ![window inLiveResize])
    return;

  bool has_browser = false;
  g_browsers_lock_.Lock();
  for (CefWindowHandle handle : g_browsers_) {
    if ([CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(handle) window] == window) {
      has_browser = true;
      break;
    }
  }
  g_browsers_lock_.Unlock();
  if (!has_browser)
    return;

  // Swing paints into the AWT content layer's intermediate buffer during
  // resizing, but that buffer may not be presented until tracking ends.
  // Display it here rather than queueing work behind the tracking loop.
  // The display callback can reenter Java, so hold no browser registry lock.
  g_displaying_awt_layer_ = true;
  @try {
    CALayer* layer = [[window contentView] layer];
    [layer setNeedsDisplay];
    [layer displayIfNeeded];
    [CATransaction flush];
  } @finally {
    g_displaying_awt_layer_ = false;
  }
}

@end  // implementation CefHandler

// Instead of adding CefBrowser as child of the windows main view, a content
// view (CefBrowserContentView) is set between the main view and the
// CefBrowser. Why?
//
// The CefBrowserContentView defines the viewable part of the browser view.
// In most cases the content view has the same size as the browser view,
// but for example if you add CefBrowser to a JScrollPane, you only want to
// see the portion of the browser window you're scrolled to. In this case
// the sizes of the content view and the browser view differ.
//
// With other words the CefBrowserContentView clips the CefBrowser to its
// displayable content.
//
// +- - - - - - - - - - - - - - - - - - - - -+
// |/   / CefBrowser/   /   /   /   /   /   /|
//    +-------------------------+  /   /   / <--- invisible part of CefBrowser
// |  | CefBrowserContentView   | /   /   /  |
//   /|                         |/   /   /
// |/ |                         |   /   /   /|
//    |                       <------------------ visible part of CefBrowser
// |  |                         | /   /   /  |
//   /|                         |/   /   /
// |/ |                         |   /   /   /|
//    |                         |  /   /   /
// |  +-------------------------+ /   /   /  |
//   /   /   /   /   /   /   /   /   /   /
// |/   /   /   /   /   /   /   /   /   /   /|
//     /   /   /   /   /   /   /   /   /   /
// |  /   /   /   /   /   /   /   /   /   /  |
// +- - - - - - - - - - - - - - - - - - - - -+
@interface CefBrowserContentView : NSView {
  CefRefPtr<CefBrowser> cefBrowser;
}

@property(readonly) BOOL isLiveResizing;

- (void)addCefBrowser:(CefRefPtr<CefBrowser>)browser;
- (void)destroyCefBrowser;
- (void)updateView:(NSDictionary*)dict;
@end  // interface CefBrowserContentView

@implementation CefBrowserContentView

@synthesize isLiveResizing;

- (id)initWithFrame:(NSRect)frameRect {
  self = [super initWithFrame:frameRect];
  cefBrowser = nullptr;
  return self;
}

- (void)dealloc {
  if (cefBrowser) {
    util::DestroyCefBrowser(cefBrowser);
  }
  [[NSNotificationCenter defaultCenter] removeObserver:self];
  cefBrowser = nullptr;
  [super dealloc];
}

- (void)setFrame:(NSRect)frameRect {
  // Instead of using the passed frame, get the visible rect from java because
  // the passed frame rect doesn't contain the clipped view part. Otherwise
  // we'll overlay some parts of the Java UI.
  if (cefBrowser.get()) {
    CefRefPtr<ClientHandler> clientHandler =
        (ClientHandler*)(cefBrowser->GetHost()->GetClient().get());

    CefRefPtr<WindowHandler> windowHandler = clientHandler->GetWindowHandler();
    if (windowHandler.get() != nullptr) {
      CefRect rect;
      windowHandler->GetRect(cefBrowser, rect);
      util_mac::TranslateRect(self, rect);
      frameRect = (NSRect){{rect.x, rect.y}, {rect.width, rect.height}};
    }
  }
  [super setFrame:frameRect];
}

- (void)addCefBrowser:(CefRefPtr<CefBrowser>)browser {
  cefBrowser = browser;
  // Track live resizing and refresh the Java clipping bounds when it ends.
  [[NSNotificationCenter defaultCenter]
      addObserver:self
         selector:@selector(windowWillStartLiveResize:)
             name:NSWindowWillStartLiveResizeNotification
           object:[self window]];
  [[NSNotificationCenter defaultCenter]
      addObserver:self
         selector:@selector(windowDidEndLiveResize:)
             name:NSWindowDidEndLiveResizeNotification
           object:[self window]];
}

- (void)destroyCefBrowser {
  [[NSNotificationCenter defaultCenter] removeObserver:self];
  cefBrowser = nullptr;
  [self removeFromSuperview];
  // Also remove all subviews so the CEF objects are released.
  for (NSView* view in [self subviews]) {
    [view removeFromSuperview];
  }
}

- (void)windowWillStartLiveResize:(NSNotification*)notification {
  isLiveResizing = YES;
}

- (void)windowDidEndLiveResize:(NSNotification*)notification {
  isLiveResizing = NO;
  [self setFrame:[self frame]];
}

- (void)updateView:(NSDictionary*)dict {
  NSRect contentRect = NSRectFromString([dict valueForKey:@"content"]);
  NSRect browserRect = NSRectFromString([dict valueForKey:@"browser"]);

  NSArray* childs = [self subviews];
  for (NSView* child in childs) {
    [child setFrame:browserRect];
    [child setNeedsDisplay:YES];
  }
  [super setFrame:contentRect];
  [self setNeedsDisplay:YES];
}

@end  // implementation CefBrowserContentView

namespace util_mac {

std::string GetAbsPath(const std::string& path) {
  char full_path[PATH_MAX];
  if (realpath(path.c_str(), full_path) == nullptr)
    return std::string();
  return full_path;
}

bool IsNSView(void* ptr) {
  id obj = (id)ptr;
  bool result = [obj isKindOfClass:[NSView class]];
  if (!result)
    NSLog(@"Expected NSView, found %@", NSStringFromClass([obj class]));
  return result;
}

CefWindowHandle CreateBrowserContentView(NSWindow* window, CefRect& orig) {
  NSView* mainView = CAST_CEF_WINDOW_HANDLE_TO_NSVIEW([window contentView]);
  TranslateRect(mainView, orig);
  NSRect frame = {{orig.x, orig.y}, {orig.width, orig.height}};

  CefBrowserContentView* contentView =
      [[CefBrowserContentView alloc] initWithFrame:frame];

  // Make the content view for the window have a layer. This will make all
  // sub-views have layers. This is necessary to ensure correct layer
  // ordering of all child views and their layers.
  [contentView setWantsLayer:YES];

  [mainView addSubview:contentView];
  [contentView setAutoresizingMask:(NSViewWidthSizable | NSViewHeightSizable)];
  [contentView setNeedsDisplay:YES];

  [contentView release];

  // Override origin before "orig" is returned because the new origin is
  // relative to the created CefBrowserContentView object
  orig.x = 0;
  orig.y = 0;
  return contentView;
}

// translate java's window origin to Obj-C's window origin
void TranslateRect(CefWindowHandle view, CefRect& orig) {
  NSRect bounds =
      [[[CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(view) window] contentView] bounds];
  orig.y = bounds.size.height - orig.height - orig.y;
}

bool CefInitializeOnMainThread(const CefMainArgs& args,
                               const CefSettings& settings,
                               CefRefPtr<ClientApp> application) {
  InitializeParams* params = [[InitializeParams alloc] init];
  params->args_ = args;
  params->settings_ = settings;
  params->application_ = application;
  params->result_ = false;

  // Block until done.
  [[CefHandler class] performSelectorOnMainThread:@selector(initialize:)
                                       withObject:params
                                    waitUntilDone:YES];
  int result = params->result_;
  [params release];
  return result;
}

void CefShutdownOnMainThread(JNIEnv* env, jobject app) {
  // AppKit can be waiting for the EDT to answer an accessibility query.
  // Return to the EDT while the AppKit shutdown is pending.
  auto java_app = std::make_shared<ScopedJNIObjectGlobal>(env, app);
  dispatch_async(dispatch_get_main_queue(), ^{
    [[CefHandler class] shutdown];
    ScopedJNIEnv callback_env;
    JNI_CALL_VOID_METHOD(callback_env, java_app->get(),
                         "handleNativeShutdownComplete", "()V");
  });
}

void CefDoMessageLoopWorkOnMainThread() {
  [[CefHandler class]
      performSelector:@selector(doMessageLoopWork)
             onThread:[NSThread mainThread]
           withObject:nil
        waitUntilDone:NO
                modes:@[ NSDefaultRunLoopMode, NSEventTrackingRunLoopMode ]];
}

void SetVisibility(CefWindowHandle handle, bool isVisible) {
  SetVisibilityParams* params = [[SetVisibilityParams alloc] init];
  params->handle_ = handle;
  params->isVisible_ = isVisible;
  [[CefHandler class] performSelectorOnMainThread:@selector(setVisibility:)
                                       withObject:params
                                    waitUntilDone:NO];
}

void ClearBrowserFocus(CefWindowHandle handle) {
  ASSERT([NSThread isMainThread]);
  g_browsers_lock_.Lock();
  bool browser_exists = g_browsers_.count(handle) > 0;
  g_browsers_lock_.Unlock();
  if (!browser_exists)
    return;

  NSView* view = CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(handle);
  // Native popups do not have an AWT parent to receive focus.
  if (![[view superview] isKindOfClass:[CefBrowserContentView class]])
    return;
  NSWindow* window = [view window];
  NSView* content_view = [window contentView];
  NSResponder* responder = [window firstResponder];
  // A delayed blur must not replace a responder now owned by another browser.
  if (content_view && [view isDescendantOf:content_view] &&
      [responder isKindOfClass:[NSView class]] &&
      [(NSView*)responder isDescendantOf:view]) {
    [window makeFirstResponder:content_view];
  }
}

void UpdateView(CefWindowHandle handle,
                CefRect contentRect,
                CefRect browserRect) {
  util_mac::TranslateRect(handle, contentRect);
  CefBrowserContentView* browser =
      (CefBrowserContentView*)[CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(handle)
          superview];
  browserRect.y = contentRect.height - browserRect.height - browserRect.y;

  NSString* contentStr = [[NSString alloc]
      initWithFormat:@"{{%d,%d},{%d,%d}", contentRect.x, contentRect.y,
                     contentRect.width, contentRect.height];
  NSString* browserStr = [[NSString alloc]
      initWithFormat:@"{{%d,%d},{%d,%d}", browserRect.x, browserRect.y,
                     browserRect.width, browserRect.height];
  NSDictionary* dict =
      [[NSDictionary alloc] initWithObjectsAndKeys:contentStr, @"content",
                                                   browserStr, @"browser", nil];
  // Apply Java bounds updates while AppKit is tracking a live resize.
  [browser
      performSelector:@selector(updateView:)
             onThread:[NSThread mainThread]
           withObject:dict
        waitUntilDone:NO
                modes:@[ NSDefaultRunLoopMode, NSEventTrackingRunLoopMode ]];
}

}  // namespace util_mac

namespace util {

void AddCefBrowser(CefRefPtr<CefBrowser> browser) {
  if (!browser.get())
    return;
  CefWindowHandle handle = browser->GetHost()->GetWindowHandle();
  if (!handle)
    return;
  ASSERT([NSThread isMainThread]);
  g_browsers_lock_.Lock();
  g_browsers_.insert(handle);
  g_browsers_lock_.Unlock();
  [NSApplication installJcefMouseMonitor];
  CefBrowserContentView* browserImpl =
      (CefBrowserContentView*)[CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(handle)
          superview];
  [browserImpl addCefBrowser:browser];
}

void DestroyCefBrowser(CefRefPtr<CefBrowser> browser) {
  if (!browser.get())
    return;
  NSView* handle =
      CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(browser->GetHost()->GetWindowHandle());
  g_browsers_lock_.Lock();
  bool browser_exists = g_browsers_.erase(handle) > 0;
  g_browsers_lock_.Unlock();
  if (!browser_exists)
    return;

  // There are some cases where the superview of CefBrowser isn't
  // a CefBrowserContentView. For example if another CefBrowser window was
  // created by calling "window.open()" in JavaScript.
  NSView* superView = [handle superview];
  if ([superView isKindOfClass:[CefBrowserContentView class]]) {
    CefBrowserContentView* browserView =
        (CefBrowserContentView*)[handle superview];
    [browserView destroyCefBrowser];
  }
}

void SetParent(CefWindowHandle handle,
               jlong parentHandle,
               base::OnceClosure callback) {
  base::RepeatingClosure* pCallback = new base::RepeatingClosure(
      base::BindRepeating([](base::OnceClosure& cb) { std::move(cb).Run(); },
                          OwnedRef(std::move(callback))));
  dispatch_async(dispatch_get_main_queue(), ^{
    g_browsers_lock_.Lock();
    bool browser_exists = g_browsers_.count(handle) > 0;
    g_browsers_lock_.Unlock();
    if (!browser_exists)
      return;

    CefBrowserContentView* browser_view =
        (CefBrowserContentView*)[CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(handle)
            superview];
    [browser_view retain];
    [browser_view removeFromSuperview];

    NSView* contentView;
    if (parentHandle) {
      NSWindow* window = (NSWindow*)parentHandle;
      contentView = [window contentView];
    } else {
      contentView =
          CAST_CEF_WINDOW_HANDLE_TO_NSVIEW(TempWindow::GetWindowHandle());
    }
    [contentView addSubview:browser_view];
    [browser_view release];
    pCallback->Run();
    delete pCallback;
  });
}

}  // namespace util
