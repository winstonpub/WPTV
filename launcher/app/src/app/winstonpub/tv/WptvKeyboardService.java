package app.winstonpub.tv;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Locale;

/** TV input method with local suggestions and explicit, user-started dictation. */
public final class WptvKeyboardService extends InputMethodService {
    private static WptvKeyboardService active;
    private static long voiceRequested;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LinearLayout board, body, letters, clipboard;

    private int originalGravity=Gravity.BOTTOM;
    private boolean narrowWindow;
    private final ArrayList<ArrayList<TextView>> rows=new ArrayList<>();
    private final ArrayList<TextView> side=new ArrayList<>();
    private boolean russian=true, shifted, capsLocked, symbols, sideFocus, centerDown, centerHeld;
    private long lastShiftTap;
    private boolean upper() { return shifted || capsLocked; }
    private int row, column, sideIndex, letterUnit;
    private float verticalAnchor=Float.NaN;
    private int selectionStart=-1, selectionEnd=-1;
    private SpeechRecognizer recognizer;
    private String voiceEditor;

    @Override public void onStartInput(EditorInfo info,boolean restarting) {
        super.onStartInput(info,restarting);
        if(!restarting) { stopVoice(); selectionStart=selectionEnd=-1; }
        active=this;
    }
    @Override public void onFinishInput() {
        stopVoice();
        if(active==this) active=null;
        super.onFinishInput();
    }
    @Override public void onDestroy() {
        stopVoice();
        handler.removeCallbacksAndMessages(null);
        if(active==this) active=null;
        super.onDestroy();
    }
    private boolean privateField() {
        EditorInfo info=getCurrentInputEditorInfo();
        if(info==null) return true;
        int cls=info.inputType & InputType.TYPE_MASK_CLASS;
        int variation=info.inputType & InputType.TYPE_MASK_VARIATION;
        return cls==InputType.TYPE_CLASS_TEXT && (variation==InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation==InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation==InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                || cls==InputType.TYPE_CLASS_NUMBER && variation==InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }
    static boolean commitVoice(String text) {
        if(active==null || text==null || active.privateField()) return false;
        InputConnection input=active.getCurrentInputConnection();
        boolean ok=input!=null && input.commitText(text,1);
        active.refresh();
        return ok;
    }
    static void voicePermissionResult(boolean granted) {
        voiceRequested=granted?SystemClock.elapsedRealtime():0;
        if(granted && active!=null) active.scheduleVoice();
    }
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public View onCreateInputView() {
        KeyboardAppearance.migrate(this);
        LinearLayout shell=new LinearLayout(this);
        shell.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        shell.setBackgroundColor(Color.TRANSPARENT);
        shell.setClipChildren(false);
        board=new LinearLayout(this);
        board.setOrientation(LinearLayout.VERTICAL);
        board.setClipChildren(false); board.setClipToPadding(false);
        shell.addView(board,new LinearLayout.LayoutParams(-1,-2));
        if(getWindow()!=null && getWindow().getWindow()!=null)
            getWindow().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        render();
        return shell;
    }
    @Override public void onStartInputView(EditorInfo info,boolean restarting) {
        super.onStartInputView(info,restarting);
        row=0; column=0; sideFocus=false;
        if(board!=null) render();
        scheduleVoice();
    }
    @Override public void onWindowShown() {
        super.onWindowShown(); scheduleVoice();
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        stopVoice(); handler.removeCallbacks(holdCenter);
        if(getWindow()!=null && getWindow().getWindow()!=null) {
            android.view.Window window=getWindow().getWindow();
            if(Build.VERSION.SDK_INT>=31) window.setBackgroundBlurRadius(0);
            if(narrowWindow) {
                window.setGravity(originalGravity);
                window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                narrowWindow=false;
            }
        }
        super.onFinishInputView(finishingInput);
    }
    @Override public void onUpdateSelection(int oldStart,int oldEnd,int newStart,int newEnd,int candidatesStart,int candidatesEnd) {
        super.onUpdateSelection(oldStart,oldEnd,newStart,newEnd,candidatesStart,candidatesEnd);
        selectionStart=newStart; selectionEnd=newEnd;
        refresh();
    }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private int keyboardWidth() {
        int w=getResources().getDisplayMetrics().widthPixels;
        int h=getResources().getDisplayMetrics().heightPixels;
        int percent=getSharedPreferences("keyboard_layout",0).getInt("height",30);
        if(percent!=30 && percent!=35 && percent!=40) percent=30;
        int rowHeight=Math.max(1,(h*percent/100-dp(10))/5);
        return Math.max(1,Math.min(w-dp(24),Math.round(rowHeight*12.5f)+dp(KeyboardLayout.ACTION_WIDTH_DP)+dp(32)));
    }
    private void render() {
        if(board==null) return;
        board.removeAllViews(); rows.clear(); side.clear();
        android.content.SharedPreferences prefs=getSharedPreferences("keyboard_layout",0);
        int style=KeyboardAppearance.normalize(prefs.getInt("panelStyle",7));
        android.view.Window window=getWindow()==null?null:getWindow().getWindow();
        if(window!=null) {
            if(!narrowWindow) originalGravity=window.getAttributes().gravity;
            narrowWindow=true;
            window.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            window.setLayout(keyboardWidth(),android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            if(Build.VERSION.SDK_INT>=31) window.setBackgroundBlurRadius(style==13?dp(32):style==14?dp(64):0);
        }
        board.setBackground(KeyboardAppearance.panel(style,getResources().getDisplayMetrics().density));
        board.setPadding(dp(16),dp(4),dp(16),dp(6));
        int percent=prefs.getInt("height",30);
        if(percent!=30 && percent!=35 && percent!=40) percent=30;
        int total=Math.max(dp(120),getResources().getDisplayMetrics().heightPixels*percent/100-dp(10));
        int keysHeight=total*4/5;
        int width=keyboardWidth();
        board.setLayoutParams(new LinearLayout.LayoutParams(width,-2));
        body=new LinearLayout(this);
        board.addView(body,new LinearLayout.LayoutParams(-1,keysHeight));
        letters=new LinearLayout(this); letters.setOrientation(LinearLayout.VERTICAL);
        clipboard=new LinearLayout(this); clipboard.setOrientation(LinearLayout.VERTICAL);
        boolean left="left".equals(prefs.getString("position","right"));
        if(left) body.addView(clipboard,new LinearLayout.LayoutParams(dp(KeyboardLayout.ACTION_WIDTH_DP),-1));
        body.addView(letters,new LinearLayout.LayoutParams(0,-1,1));
        if(!left) body.addView(clipboard,new LinearLayout.LayoutParams(dp(KeyboardLayout.ACTION_WIDTH_DP),-1));
        letterUnit=Math.max(1,(width-dp(32)-dp(KeyboardLayout.ACTION_WIDTH_DP)-Math.round((width-dp(32)-dp(KeyboardLayout.ACTION_WIDTH_DP))/13f))/12-2*dp(3));
        String[][] layout=KeyboardLayout.rows(russian,symbols,upper());
        for(String[] labels:layout) {
            LinearLayout line=new LinearLayout(this);
            letters.addView(line,new LinearLayout.LayoutParams(-1,0,1));
            ArrayList<TextView> cells=new ArrayList<>(); rows.add(cells);
            for(String label:labels) {
                TextView cell=key(label,style,()->type(label));
                if(russian && (label.equals("е") || label.equals("Е")))
                    cell.setOnLongClickListener(v->{type(upper()?"Ё":"ё");return true;});
                addCell(line,cell,KeyboardLayout.weight(label)); cells.add(cell);
            }
        }
        for(String label:KeyboardLayout.CLIPBOARD) {
            TextView cell=key(label,style,()->{if(label.equals(KeyboardLayout.MIC)) voice(); else type(label);});
            if(label.equals("Копировать")) cell.setOnLongClickListener(v->{type("Вырезать");return true;});
            addVerticalCell(clipboard,cell); side.add(cell);
        }
        verticalAnchor=Float.NaN;
        row=Math.min(row,rows.size()-1);
        column=Math.min(column,rows.get(row).size()-1);
        refresh(); highlight();
    }
    private TextView key(String label,int style,Runnable action) {
        TextView view=new TextView(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                String text=String.valueOf(getTag());
                if(text.equals(KeyboardLayout.SPACE)) return;
                if(text.equals(KeyboardLayout.SHIFT) && capsLocked) text=KeyboardLayout.SHIFT_LOCK;
                if(KeyboardLayout.action(text)) KeyboardAppearance.drawActionIcon(canvas,getPaint(),text,getWidth(),getHeight());
                else KeyboardAppearance.drawLabel(canvas,getPaint(),text,0,0,getWidth(),getHeight(),letterUnit,.9f);
            }
        };
        view.setTag(label); view.setContentDescription(label);
        view.setGravity(Gravity.CENTER); view.setBackground(KeyboardAppearance.key(style,getResources().getDisplayMetrics().density,false));
        view.setOnClickListener(v->action.run());
        return view;
    }
    private void addCell(LinearLayout parent,TextView cell,float weight) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,weight);
        int gap=dp(3); lp.setMargins(gap,gap,gap,gap); parent.addView(cell,lp);
    }
    private void addVerticalCell(LinearLayout parent,TextView cell) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);
        int gap=dp(3); lp.setMargins(gap,gap,gap,gap); parent.addView(cell,lp);
    }
    private void refresh() {
        for(TextView key:side) key.invalidate();
    }
    private void type(String label) {
        InputConnection input=getCurrentInputConnection(); if(input==null) return;
        switch(label) {
            case "Копировать": input.performContextMenuAction(android.R.id.copy); break;
            case "Вставить": input.performContextMenuAction(android.R.id.paste); break;
            case "Вырезать": input.performContextMenuAction(android.R.id.cut); break;
            case "Выделить всё":
                if(!input.performContextMenuAction(android.R.id.selectAll)) {
                    android.view.inputmethod.ExtractedText all=input.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(),0);
                    if(all!=null && all.text!=null) input.setSelection(all.startOffset,all.startOffset+all.text.length());
                }
                break;
            case "⇧":
                long now=SystemClock.uptimeMillis();
                if(capsLocked) {capsLocked=false;shifted=false;lastShiftTap=0;}
                else if(shifted && lastShiftTap!=0 && now-lastShiftTap<=400) {
                    capsLocked=true;shifted=false;lastShiftTap=0;
                } else {shifted=!shifted;lastShiftTap=shifted?now:0;}
                render(); return;
            case "?123": symbols=true; shifted=false; capsLocked=false; lastShiftTap=0; render(); return;
            case KeyboardLayout.LEFT: case KeyboardLayout.RIGHT:
                int keyCode=label.equals(KeyboardLayout.LEFT)?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT;
                input.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,keyCode));
                input.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,keyCode));
                break;
            case "ABC": case "АБВ":
                if(symbols) symbols=false; else russian=!russian;
                shifted=false; capsLocked=false; lastShiftTap=0; render(); return;
            case "⌫":
                CharSequence selected=null;
                try {selected=input.getSelectedText(0);} catch(RuntimeException ignored) {}
                if((selected!=null && selected.length()>0) || (selectionStart>=0 && selectionEnd>=0 && selectionStart!=selectionEnd)) {
                    input.commitText("",1);
                } else {
                    // DEL is handled by the editor and also removes selections in editors
                    // that do not expose getSelectedText or selection offsets.
                    if(!input.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DEL)))
                        input.deleteSurroundingTextInCodePoints(1,0);
                    else input.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DEL));
                }
                break;
            case "Готово": sendDefaultEditorAction(true); requestHideSelf(0); return;
            case "Пробел": input.commitText(" ",1); break;
            default:
                input.commitText(label,1);
                if(shifted && Character.isLetter(label.charAt(0))) {
                    shifted=false;lastShiftTap=0;render();return;
                }
                lastShiftTap=0;
        }
        refresh();
    }
    private boolean longType(String label) {
        if(label.equals("Копировать")) {type("Вырезать");return true;}
        if(russian && (label.equals("е") || label.equals("Е"))) {type(upper()?"Ё":"ё");return true;}
        return false;
    }
    private String editorId() {
        EditorInfo info=getCurrentInputEditorInfo();
        return info==null?"":info.packageName+":"+info.fieldId+":"+info.inputType;
    }
    private void scheduleVoice() {
        if(voiceRequested==0) return;
        if(SystemClock.elapsedRealtime()-voiceRequested>20000) {voiceRequested=0;return;}
        handler.postDelayed(()->{
            if(active==this && isInputViewShown() && voiceRequested!=0) {
                voiceRequested=0; voice();
            }
        },350);
    }
    private void voice() {
        if(privateField()) {Toast.makeText(this,"Голосовой ввод недоступен для этого поля",Toast.LENGTH_SHORT).show();return;}
        if(recognizer!=null) {recognizer.stopListening();return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            try {startActivity(new Intent(this,VoicePermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
            catch(RuntimeException e) {Toast.makeText(this,"Не удалось открыть запрос микрофона",Toast.LENGTH_LONG).show();}
            return;
        }
        boolean local=Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this);
        if(!local && !SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this,"На телевизоре нет службы распознавания речи",Toast.LENGTH_LONG).show();return;
        }
        try {
            voiceEditor=editorId();
            recognizer=local?SpeechRecognizer.createOnDeviceSpeechRecognizer(this):SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(android.os.Bundle p) {}
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float v) {}
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() {}
                public void onPartialResults(android.os.Bundle b) {}
                public void onEvent(int e,android.os.Bundle b) {}
                public void onError(int error) {
                    if(recognizer==null) return;
                    stopVoice();
                    Toast.makeText(WptvKeyboardService.this,error==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                            ?"Нет доступа к микрофону":error==SpeechRecognizer.ERROR_NO_MATCH || error==SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            ?"Речь не распознана":"Ошибка распознавания речи · "+error,Toast.LENGTH_LONG).show();
                }
                public void onResults(android.os.Bundle b) {
                    if(recognizer==null) return;
                    java.util.ArrayList<String> words=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    boolean same=editorId().equals(voiceEditor) && active==WptvKeyboardService.this && !privateField();
                    stopVoice();
                    if(same && words!=null && !words.isEmpty()) {
                        InputConnection input=getCurrentInputConnection();
                        if(input!=null) {input.commitText(words.get(0),1);}
                        refresh();
                    }
                }
            });
            Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,russian?"ru-RU":"en-US")
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
            recognizer.startListening(intent); refresh();
            handler.postDelayed(voiceTimeout,30000);
        } catch(RuntimeException e) {
            stopVoice(); Toast.makeText(this,"Не удалось запустить распознавание речи",Toast.LENGTH_LONG).show();
        }
    }
    private final Runnable voiceTimeout=()->stopVoice();
    private void stopVoice() {
        handler.removeCallbacks(voiceTimeout);
        if(recognizer!=null) {
            SpeechRecognizer old=recognizer; recognizer=null;
            try {old.cancel();old.destroy();} catch(RuntimeException ignored) {}
            refresh();
        }
    }
    private TextView current() {
        if(sideFocus) return side.get(Math.max(0,Math.min(side.size()-1,sideIndex)));
        row=Math.max(0,Math.min(rows.size()-1,row));
        column=Math.max(0,Math.min(rows.get(row).size()-1,column));
        return rows.get(row).get(column);
    }
    private void highlight() {
        if(rows.isEmpty() || side.isEmpty()) return;
        int style=KeyboardAppearance.normalize(getSharedPreferences("keyboard_layout",0).getInt("panelStyle",7));
        float density=getResources().getDisplayMetrics().density;
        TextView selected=current();
        ArrayList<TextView> all=new ArrayList<>(side);
        for(ArrayList<TextView> line:rows) all.addAll(line);
        for(TextView key:all) {
            if(KeyboardLayout.DONE.equals(key.getTag())) {
                android.graphics.drawable.GradientDrawable done=new android.graphics.drawable.GradientDrawable();
                done.setColor(Accent.EDGE[Prefs.accent()]);done.setCornerRadius(dp(10));
                if(key==selected) done.setStroke(dp(2),Color.WHITE);
                key.setBackground(done);
                key.getPaint().setColor(Color.BLACK);
            } else key.setBackground(KeyboardAppearance.key(style,density,key==selected));
        }
    }
    private final Runnable holdCenter=()->{
        if(centerDown && !rows.isEmpty()) centerHeld=longType(String.valueOf(current().getTag()));
    };
    // Keep the horizontal position while moving vertically through rows of different widths.
    private float centerX(View v) {
        int[] location=new int[2];
        v.getLocationInWindow(location);
        return location[0]+v.getWidth()/2f;
    }
    private void moveVertical(int delta) {
        if(sideFocus) {
            sideIndex=(sideIndex+delta+side.size())%side.size();
            verticalAnchor=Float.NaN;
            return;
        }
        if(Float.isNaN(verticalAnchor)) verticalAnchor=centerX(current());
        row=(row+delta+rows.size())%rows.size();
        int best=0;
        float distance=Float.MAX_VALUE;
        for(int i=0;i<rows.get(row).size();i++) {
            float d=Math.abs(centerX(rows.get(row).get(i))-verticalAnchor);
            if(d<distance) {distance=d;best=i;}
        }
        column=best;
    }
    private void moveHorizontal(boolean right,boolean sideOnLeft) {
        verticalAnchor=Float.NaN;
        if(sideFocus) {
            row=Math.min(rows.size()-1,sideIndex);
            sideFocus=false;
            // Going outwards from the side buttons wraps to the opposite end of the row.
            column=right?0:rows.get(row).size()-1;
            return;
        }
        int next=column+(right?1:-1), count=rows.get(row).size();
        if(next>=0 && next<count) {column=next;return;}
        boolean adjacentToSide=(sideOnLeft && !right) || (!sideOnLeft && right);
        if(adjacentToSide) {sideFocus=true;sideIndex=row%side.size();}
        else column=right?0:count-1;
    }
    @Override public boolean onKeyDown(int code,KeyEvent event) {
        if(rows.isEmpty() || !isInputViewShown()) return super.onKeyDown(code,event);
        boolean left="left".equals(getSharedPreferences("keyboard_layout",0).getString("position","right"));
        switch(code) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if(event.getRepeatCount()==0) {centerDown=true;centerHeld=false;handler.postDelayed(holdCenter,550);}
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                moveVertical(-1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                moveVertical(1); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
                moveHorizontal(code==KeyEvent.KEYCODE_DPAD_RIGHT,left); break;
            default: return super.onKeyDown(code,event);
        }
        highlight();return true;
    }
    @Override public boolean onKeyUp(int code,KeyEvent event) {
        if(isInputViewShown() && !rows.isEmpty()) {
            if(code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER) {
                handler.removeCallbacks(holdCenter);
                if(centerDown && !centerHeld && !event.isCanceled()) {
                    current().performClick();
                }
                centerDown=centerHeld=false;return true;
            }
            if(code>=KeyEvent.KEYCODE_DPAD_UP && code<=KeyEvent.KEYCODE_DPAD_RIGHT) return true;
        }
        return super.onKeyUp(code,event);
    }
}
