// Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
// reserved. Use of this source code is governed by a BSD-style license that
// can be found in the LICENSE file.

#include "keyboard_event_utils.h"

#include "include/cef_input_event_utils.h"
#include "jni_scoped_helpers.h"
#include "jni_util.h"

namespace {

uint32_t GetNamedKey(JNIEnv* env, jclass cls, int key_code) {
#define NAMED_KEY(java_key, cef_key)                               \
  static int key_##java_key = -1;                                  \
  if (key_##java_key == -1 &&                                      \
      !GetJNIFieldStaticInt(env, cls, #java_key, &key_##java_key)) \
    return CEF_DOM_KEY_NONE;                                       \
  if (key_code == key_##java_key)                                  \
    return CEF_DOM_KEY_##cef_key;

  NAMED_KEY(VK_BACK_SPACE, BACKSPACE);
  NAMED_KEY(VK_TAB, TAB);
  NAMED_KEY(VK_ENTER, ENTER);
  NAMED_KEY(VK_CANCEL, CANCEL);
  NAMED_KEY(VK_CLEAR, CLEAR);
  NAMED_KEY(VK_SHIFT, SHIFT);
  NAMED_KEY(VK_CONTROL, CONTROL);
  NAMED_KEY(VK_ALT, ALT);
  NAMED_KEY(VK_ALT_GRAPH, ALT_GRAPH);
  NAMED_KEY(VK_META, META);
  NAMED_KEY(VK_WINDOWS, META);
  NAMED_KEY(VK_PAUSE, PAUSE);
  NAMED_KEY(VK_CAPS_LOCK, CAPS_LOCK);
  NAMED_KEY(VK_ESCAPE, ESCAPE);
  NAMED_KEY(VK_PAGE_UP, PAGE_UP);
  NAMED_KEY(VK_PAGE_DOWN, PAGE_DOWN);
  NAMED_KEY(VK_END, END);
  NAMED_KEY(VK_HOME, HOME);
  NAMED_KEY(VK_LEFT, ARROW_LEFT);
  NAMED_KEY(VK_UP, ARROW_UP);
  NAMED_KEY(VK_RIGHT, ARROW_RIGHT);
  NAMED_KEY(VK_DOWN, ARROW_DOWN);
  NAMED_KEY(VK_KP_LEFT, ARROW_LEFT);
  NAMED_KEY(VK_KP_UP, ARROW_UP);
  NAMED_KEY(VK_KP_RIGHT, ARROW_RIGHT);
  NAMED_KEY(VK_KP_DOWN, ARROW_DOWN);
  NAMED_KEY(VK_DELETE, DEL);
  NAMED_KEY(VK_NUM_LOCK, NUM_LOCK);
  NAMED_KEY(VK_SCROLL_LOCK, SCROLL_LOCK);
  NAMED_KEY(VK_PRINTSCREEN, PRINT_SCREEN);
  NAMED_KEY(VK_INSERT, INSERT);
  NAMED_KEY(VK_HELP, HELP);
  NAMED_KEY(VK_CONTEXT_MENU, CONTEXT_MENU);
  NAMED_KEY(VK_FINAL, FINAL_MODE);
  NAMED_KEY(VK_CONVERT, CONVERT);
  NAMED_KEY(VK_NONCONVERT, NON_CONVERT);
  NAMED_KEY(VK_ACCEPT, ACCEPT);
  NAMED_KEY(VK_MODECHANGE, MODE_CHANGE);
  NAMED_KEY(VK_KANA, KANA_MODE);
  NAMED_KEY(VK_KANJI, KANJI_MODE);
  NAMED_KEY(VK_ALPHANUMERIC, ALPHANUMERIC);
  NAMED_KEY(VK_KATAKANA, KATAKANA);
  NAMED_KEY(VK_HIRAGANA, HIRAGANA);
  NAMED_KEY(VK_FULL_WIDTH, ZENKAKU);
  NAMED_KEY(VK_HALF_WIDTH, HANKAKU);
  NAMED_KEY(VK_ROMAN_CHARACTERS, ROMAJI);
  NAMED_KEY(VK_ALL_CANDIDATES, ALL_CANDIDATES);
  NAMED_KEY(VK_PREVIOUS_CANDIDATE, PREVIOUS_CANDIDATE);
  NAMED_KEY(VK_CODE_INPUT, CODE_INPUT);
  NAMED_KEY(VK_JAPANESE_KATAKANA, KATAKANA);
  NAMED_KEY(VK_JAPANESE_HIRAGANA, HIRAGANA);
  NAMED_KEY(VK_JAPANESE_ROMAN, ROMAJI);
  NAMED_KEY(VK_KANA_LOCK, KANA_MODE);
  NAMED_KEY(VK_INPUT_METHOD_ON_OFF, MODE_CHANGE);
  NAMED_KEY(VK_CUT, CUT);
  NAMED_KEY(VK_COPY, COPY);
  NAMED_KEY(VK_PASTE, PASTE);
  NAMED_KEY(VK_UNDO, UNDO);
  NAMED_KEY(VK_AGAIN, AGAIN);
  NAMED_KEY(VK_FIND, FIND);
  NAMED_KEY(VK_PROPS, PROPS);
  NAMED_KEY(VK_STOP, BROWSER_STOP);
  NAMED_KEY(VK_COMPOSE, COMPOSE);
  NAMED_KEY(VK_BEGIN, CLEAR);
  NAMED_KEY(VK_F1, F1);
  NAMED_KEY(VK_F2, F2);
  NAMED_KEY(VK_F3, F3);
  NAMED_KEY(VK_F4, F4);
  NAMED_KEY(VK_F5, F5);
  NAMED_KEY(VK_F6, F6);
  NAMED_KEY(VK_F7, F7);
  NAMED_KEY(VK_F8, F8);
  NAMED_KEY(VK_F9, F9);
  NAMED_KEY(VK_F10, F10);
  NAMED_KEY(VK_F11, F11);
  NAMED_KEY(VK_F12, F12);
  NAMED_KEY(VK_F13, F13);
  NAMED_KEY(VK_F14, F14);
  NAMED_KEY(VK_F15, F15);
  NAMED_KEY(VK_F16, F16);
  NAMED_KEY(VK_F17, F17);
  NAMED_KEY(VK_F18, F18);
  NAMED_KEY(VK_F19, F19);
  NAMED_KEY(VK_F20, F20);
  NAMED_KEY(VK_F21, F21);
  NAMED_KEY(VK_F22, F22);
  NAMED_KEY(VK_F23, F23);
  NAMED_KEY(VK_F24, F24);
#undef NAMED_KEY

  JNI_STATIC_DEFINE_INT_RV(env, cls, VK_DEAD_GRAVE, CEF_DOM_KEY_NONE);
  JNI_STATIC_DEFINE_INT_RV(env, cls, VK_DEAD_SEMIVOICED_SOUND,
                           CEF_DOM_KEY_NONE);
  // AWT's contiguous VK_DEAD_* constants, in declaration order.
  constexpr uint32_t kDeadCharacters[] = {
      0x0300, 0x0301, 0x0302, 0x0303, 0x0304, 0x0306, 0x0307, 0x0308,
      0x030a, 0x030b, 0x030c, 0x0327, 0x0328, 0x0345, 0x3099, 0x309a};
  if (key_code >= JNI_STATIC(VK_DEAD_GRAVE) &&
      key_code <= JNI_STATIC(VK_DEAD_SEMIVOICED_SOUND)) {
    return CEF_DOM_KEY_DEAD_FLAG |
           kDeadCharacters[key_code - JNI_STATIC(VK_DEAD_GRAVE)];
  }
  return CEF_DOM_KEY_NONE;
}

uint32_t GetLogicalCharacter(JNIEnv* env,
                             jclass cls,
                             int key_code,
                             bool shift) {
  if (key_code >= 'A' && key_code <= 'Z')
    return key_code + (shift ? 0 : 'a' - 'A');
  if (!shift && key_code >= '0' && key_code <= '9')
    return key_code;
#define CHARACTER_KEY(java_key, character)                         \
  static int key_##java_key = -1;                                  \
  if (key_##java_key == -1 &&                                      \
      !GetJNIFieldStaticInt(env, cls, #java_key, &key_##java_key)) \
    return CEF_DOM_KEY_NONE;                                       \
  if (key_code == key_##java_key)                                  \
    return character;
  CHARACTER_KEY(VK_SPACE, ' ');
  // Base punctuation VKs do not identify their layout-dependent shifted
  // glyph when AWT omitted the character. Preserve unknown in that case.
  if (shift)
    return 0;
  CHARACTER_KEY(VK_COMMA, ',');
  CHARACTER_KEY(VK_MINUS, '-');
  CHARACTER_KEY(VK_PERIOD, '.');
  CHARACTER_KEY(VK_SLASH, '/');
  CHARACTER_KEY(VK_SEMICOLON, ';');
  CHARACTER_KEY(VK_EQUALS, '=');
  CHARACTER_KEY(VK_OPEN_BRACKET, '[');
  CHARACTER_KEY(VK_BACK_SLASH, '\\');
  CHARACTER_KEY(VK_CLOSE_BRACKET, ']');
  CHARACTER_KEY(VK_BACK_QUOTE, '`');
  CHARACTER_KEY(VK_QUOTE, '\'');
  CHARACTER_KEY(VK_AMPERSAND, '&');
  CHARACTER_KEY(VK_ASTERISK, '*');
  CHARACTER_KEY(VK_QUOTEDBL, '"');
  CHARACTER_KEY(VK_LESS, '<');
  CHARACTER_KEY(VK_GREATER, '>');
  CHARACTER_KEY(VK_BRACELEFT, '{');
  CHARACTER_KEY(VK_BRACERIGHT, '}');
  CHARACTER_KEY(VK_AT, '@');
  CHARACTER_KEY(VK_COLON, ':');
  CHARACTER_KEY(VK_CIRCUMFLEX, '^');
  CHARACTER_KEY(VK_DOLLAR, '$');
  CHARACTER_KEY(VK_EURO_SIGN, 0x20ac);
  CHARACTER_KEY(VK_EXCLAMATION_MARK, '!');
  CHARACTER_KEY(VK_INVERTED_EXCLAMATION_MARK, 0xa1);
  CHARACTER_KEY(VK_LEFT_PARENTHESIS, '(');
  CHARACTER_KEY(VK_NUMBER_SIGN, '#');
  CHARACTER_KEY(VK_PLUS, '+');
  CHARACTER_KEY(VK_RIGHT_PARENTHESIS, ')');
  CHARACTER_KEY(VK_UNDERSCORE, '_');
#undef CHARACTER_KEY
  return 0;
}

#if defined(OS_WIN) || defined(OS_LINUX)
uint32_t GetPhysicalKey(unsigned int scan_code, bool windows) {
  if (!scan_code)
    return CEF_DOM_CODE_NONE;

  struct Mapping {
    uint32_t dom_code;
    unsigned int windows;
    unsigned int xkb;
  };
#define DOM_CODE(usb, evdev, xkb, win, mac, code, id) \
  { usb, win, xkb }
#define DOM_CODE_DECLARATION constexpr Mapping kMappings[] =
#include "include/base/internal/cef_dom_code_data.inc"
#undef DOM_CODE_DECLARATION
#undef DOM_CODE
  for (const auto& mapping : kMappings) {
    if (scan_code == (windows ? mapping.windows : mapping.xkb))
      return mapping.dom_code;
  }
  return CEF_DOM_CODE_NONE;
}
#endif

bool IsModifier(uint32_t key) {
  return key == CEF_DOM_KEY_SHIFT || key == CEF_DOM_KEY_CONTROL ||
         key == CEF_DOM_KEY_ALT || key == CEF_DOM_KEY_ALT_GRAPH ||
         key == CEF_DOM_KEY_META;
}

bool IsPrintable(uint32_t character) {
  return character >= 0x20 && character <= 0x10ffff && character != 0x7f &&
         character != 0xffff;
}

bool IsSurrogate(uint32_t character) {
  return character >= 0xd800 && character <= 0xdfff;
}

}  // namespace

bool GetCefKeyboardEvent(JNIEnv* env,
                         jobject key_event,
                         CefKeyboardInputEvent& result) {
  ScopedJNIClass cls(env, env->GetObjectClass(key_event));
  if (!cls)
    return false;

  JNI_STATIC_DEFINE_INT_RV(env, cls, KEY_PRESSED, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, KEY_RELEASED, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, KEY_TYPED, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, KEY_LOCATION_LEFT, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, KEY_LOCATION_RIGHT, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, KEY_LOCATION_NUMPAD, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, SHIFT_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, CTRL_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, ALT_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, META_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, ALT_GRAPH_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, BUTTON1_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, BUTTON2_DOWN_MASK, false);
  JNI_STATIC_DEFINE_INT_RV(env, cls, BUTTON3_DOWN_MASK, false);

  int type, key_code, location, modifiers;
  char16_t character;
  if (!CallJNIMethodI_V(env, cls, key_event, "getID", &type) ||
      !CallJNIMethodI_V(env, cls, key_event, "getKeyCode", &key_code) ||
      !CallJNIMethodI_V(env, cls, key_event, "getKeyLocation", &location) ||
      !CallJNIMethodI_V(env, cls, key_event, "getModifiersEx", &modifiers) ||
      !CallJNIMethodC_V(env, cls, key_event, "getKeyChar", &character)) {
    return false;
  }

  CefKeyboardInputEvent event;
  // AWT getWhen() is wall-clock time. Zero selects CEF's monotonic send time.
  if (type == JNI_STATIC(KEY_TYPED)) {
    if (!character || character == 0xffff)
      return false;
    event.type = KEYEVENT_CHAR;
    // AWT uses LF for Enter; normalize before deriving identity or either
    // text buffer so all three describe the same insertion command.
    if (character == '\n')
      character = '\r';
  } else if (type == JNI_STATIC(KEY_PRESSED)) {
    event.type = KEYEVENT_RAWKEYDOWN;
  } else if (type == JNI_STATIC(KEY_RELEASED)) {
    event.type = KEYEVENT_KEYUP;
  } else {
    return false;
  }

  // Windows defines VK_* macros. Keep Java field names out of macro expansion.
  static int java_vk_divide = -1;
  if (java_vk_divide == -1 &&
      !GetJNIFieldStaticInt(env, cls, "VK_DIVIDE", &java_vk_divide))
    return false;

#define MODIFIER(java_mask, cef_flag)    \
  if (modifiers & JNI_STATIC(java_mask)) \
    event.modifiers |= cef_flag;
  MODIFIER(SHIFT_DOWN_MASK, EVENTFLAG_SHIFT_DOWN);
  MODIFIER(CTRL_DOWN_MASK, EVENTFLAG_CONTROL_DOWN);
  MODIFIER(ALT_DOWN_MASK, EVENTFLAG_ALT_DOWN);
  MODIFIER(META_DOWN_MASK, EVENTFLAG_COMMAND_DOWN);
  MODIFIER(ALT_GRAPH_DOWN_MASK, EVENTFLAG_ALTGR_DOWN);
  MODIFIER(BUTTON1_DOWN_MASK, EVENTFLAG_LEFT_MOUSE_BUTTON);
  MODIFIER(BUTTON2_DOWN_MASK, EVENTFLAG_MIDDLE_MOUSE_BUTTON);
  MODIFIER(BUTTON3_DOWN_MASK, EVENTFLAG_RIGHT_MOUSE_BUTTON);
#undef MODIFIER

#if defined(OS_LINUX)
  // AWT may report AltGr as Ctrl+Alt+AltGraph (the Windows encoding). Blink on
  // Linux never inserts text for Control-modified characters, so keep only
  // AltGraph to match native XKB Level 3 input.
  constexpr uint32_t kCtrlAlt = EVENTFLAG_CONTROL_DOWN | EVENTFLAG_ALT_DOWN;
  if ((event.modifiers & EVENTFLAG_ALTGR_DOWN) &&
      (event.modifiers & kCtrlAlt) == kCtrlAlt) {
    event.modifiers &= ~kCtrlAlt;
  }
#endif

  if (location == JNI_STATIC(KEY_LOCATION_NUMPAD))
    event.modifiers |= EVENTFLAG_IS_KEY_PAD;

  if (event.type != KEYEVENT_CHAR) {
    event.dom_key = GetNamedKey(env, cls, key_code);
    if (IsModifier(event.dom_key)) {
      if (location == JNI_STATIC(KEY_LOCATION_LEFT))
        event.modifiers |= EVENTFLAG_IS_LEFT;
      else if (location == JNI_STATIC(KEY_LOCATION_RIGHT))
        event.modifiers |= EVENTFLAG_IS_RIGHT;
    }

#if defined(OS_WIN)
    // AWT's scancode omits the E0 prefix. Retain unknown identity rather than
    // confusing keypad/navigation keys or left/right modifiers.
    jlong scan_code = 0;
    GetJNIFieldLong(env, cls, key_event, "scancode", &scan_code);
    const bool ambiguous_modifier = IsModifier(event.dom_key) &&
                                    location != JNI_STATIC(KEY_LOCATION_LEFT) &&
                                    location != JNI_STATIC(KEY_LOCATION_RIGHT);
    if (scan_code > 0 && scan_code < 0x100 && !ambiguous_modifier) {
      const bool extended = event.dom_key == CEF_DOM_KEY_NUM_LOCK ||
                            event.dom_key == CEF_DOM_KEY_PRINT_SCREEN ||
                            event.dom_key == CEF_DOM_KEY_META ||
                            event.dom_key == CEF_DOM_KEY_CONTEXT_MENU ||
                            (event.dom_key == CEF_DOM_KEY_ENTER &&
                             location == JNI_STATIC(KEY_LOCATION_NUMPAD)) ||
                            ((event.dom_key == CEF_DOM_KEY_CONTROL ||
                              event.dom_key == CEF_DOM_KEY_ALT ||
                              event.dom_key == CEF_DOM_KEY_ALT_GRAPH) &&
                             location == JNI_STATIC(KEY_LOCATION_RIGHT)) ||
                            (location != JNI_STATIC(KEY_LOCATION_NUMPAD) &&
                             (event.dom_key == CEF_DOM_KEY_INSERT ||
                              event.dom_key == CEF_DOM_KEY_DEL ||
                              event.dom_key == CEF_DOM_KEY_HOME ||
                              event.dom_key == CEF_DOM_KEY_END ||
                              event.dom_key == CEF_DOM_KEY_PAGE_UP ||
                              event.dom_key == CEF_DOM_KEY_PAGE_DOWN ||
                              event.dom_key == CEF_DOM_KEY_ARROW_LEFT ||
                              event.dom_key == CEF_DOM_KEY_ARROW_RIGHT ||
                              event.dom_key == CEF_DOM_KEY_ARROW_UP ||
                              event.dom_key == CEF_DOM_KEY_ARROW_DOWN)) ||
                            key_code == java_vk_divide;
      event.dom_code = GetPhysicalKey(
          static_cast<unsigned int>(scan_code) | (extended ? 0xe000 : 0), true);
      // OpenJDK's cached MapVirtualKey(VK_SHIFT) scan code is left Shift
      // even when AWT recorded a right-side transition.
      if (event.dom_key == CEF_DOM_KEY_SHIFT) {
        event.dom_code = location == JNI_STATIC(KEY_LOCATION_RIGHT)
                             ? CEF_DOM_CODE_SHIFT_RIGHT
                             : CEF_DOM_CODE_SHIFT_LEFT;
      }
    }
#elif defined(OS_LINUX)
    jlong raw_code = 0;
    GetJNIFieldLong(env, cls, key_event, "rawCode", &raw_code);
    if (raw_code > 0 && raw_code <= 0xffff)
      event.dom_code =
          GetPhysicalKey(static_cast<unsigned int>(raw_code), false);
#endif
    // macOS AWT does not retain the NSEvent keyCode in KeyEvent. In particular,
    // its default rawCode=0 is not proof of the physical ANSI A key.
  }

  if (event.dom_key == CEF_DOM_KEY_ENTER && character == '\n')
    character = '\r';

  const bool dead =
      (event.dom_key & CEF_DOM_KEY_DEAD_FLAG) == CEF_DOM_KEY_DEAD_FLAG;
  if (event.type == KEYEVENT_CHAR ||
      (!dead && !IsModifier(event.dom_key) && character != 0xffff)) {
    // KEY_TYPED is authoritative insertion text, even for isolated UTF-16
    // surrogate units. AWT delivers those in separate events.
    event.text[0] = character;
    if (!(modifiers & (JNI_STATIC(CTRL_DOWN_MASK) | JNI_STATIC(ALT_DOWN_MASK) |
                       JNI_STATIC(ALT_GRAPH_DOWN_MASK)))) {
      // Meta does not transform AWT's character. Keep it for unhandled
      // Command-key editing shortcuts, including the detailed sample handler.
      event.unmodified_text[0] = character;
    }
  }

  if (!event.dom_key) {
    uint32_t logical = character;
    if (event.type != KEYEVENT_CHAR && !IsPrintable(logical) &&
        !(modifiers & JNI_STATIC(SHIFT_DOWN_MASK))) {
      // Some AWT peers retain the layout's base Unicode even when Ctrl
      // replaced keyChar with a control character. Do not infer a physical
      // key from this value, or assume it includes Shift/Caps Lock state.
      jlong primary = 0;
      if (GetJNIFieldLong(env, cls, key_event, "primaryLevelUnicode",
                          &primary) &&
          primary >= 0 && primary <= 0x10ffff &&
          IsPrintable(static_cast<uint32_t>(primary)) &&
          !IsSurrogate(static_cast<uint32_t>(primary))) {
        logical = static_cast<uint32_t>(primary);
      }
    }
    if (!IsPrintable(logical) && event.type != KEYEVENT_CHAR) {
      // AWT logical VK values can identify a key even when a shortcut has
      // replaced its text. This conveys no physical key position.
      logical = GetLogicalCharacter(env, cls, key_code,
                                    modifiers & JNI_STATIC(SHIFT_DOWN_MASK));
    }
    const bool typed_command =
        event.type == KEYEVENT_CHAR &&
        (logical == '\b' || logical == '\t' || logical == '\r' ||
         logical == 0x1b || logical == 0x7f);
    if ((IsPrintable(logical) && !IsSurrogate(logical)) || typed_command) {
      event.dom_key = CEF_DOM_KEY_UNICODE_FLAG | logical;
    }
  }

  if (event.type == KEYEVENT_CHAR) {
    event.windows_key_code = event.text[0];
  } else {
    event.windows_key_code =
        CefWindowsKeyCodeFromDomCodeAndKey(event.dom_code, event.dom_key);
    // AWT distinguishes the logical keypad keys even without a native scan
    // code (for example, when an application constructs its own KeyEvent).
    static int java_vk_numpad0 = -1;
    if (java_vk_numpad0 == -1 &&
        !GetJNIFieldStaticInt(env, cls, "VK_NUMPAD0", &java_vk_numpad0))
      return false;
    if (key_code >= java_vk_numpad0 && key_code <= java_vk_divide) {
      event.windows_key_code = 0x60 + key_code - java_vk_numpad0;
    }
  }

#if defined(OS_WIN)
  // AWT does not retain WM_SYSKEY* classification. Preserve the usual Alt
  // classification without treating AltGr text as a native menu accelerator.
  event.is_system_key =
      (event.modifiers & EVENTFLAG_ALT_DOWN) &&
      !(event.modifiers & (EVENTFLAG_CONTROL_DOWN | EVENTFLAG_ALTGR_DOWN));
#endif
  result = event;
  return true;
}
