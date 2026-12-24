package app.winstonpub.tv;

import android.inputmethodservice.InputMethodService;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/** Remote friendly system input method. */
public final class WptvKeyboardService extends InputMethodService {
    private static WptvKeyboardService active;
    @Override public void onStartInput(android.view.inputmethod.EditorInfo info,boolean restarting) {
        super.onStartInput(info,restarting);active=this;
    }
    @Override public void onFinishInput() {
        if(active==this)active=null;
        super.onFinishInput();
    }
    @Override public void onDestroy() {
        if(active==this)active=null;
        super.onDestroy();
    }
    static boolean commitVoice(String text) {
        if(active==null || text==null) return false;
        android.view.inputmethod.EditorInfo info=active.getCurrentInputEditorInfo();
        if(info==null) return false;
        int variation=info.inputType & android.text.InputType.TYPE_MASK_VARIATION;
        if(variation==android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation==android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation==android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation==android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD) return false;
        InputConnection input=active.getCurrentInputConnection();
        return input!=null && input.commitText(text,1);
    }
    private LinearLayout board;
    private KeyboardGlass glass;
    private LinearLayout shell;
    private LinearLayout letterArea;
    private final ArrayList<ArrayList<TextView>> keys = new ArrayList<>();
    private boolean russian = true, shifted, symbols;
    private int row = 1, column;

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
        KeyboardAppearance.migrate(this);
        shell = new LinearLayout(this);
        shell.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        shell.setBackgroundColor(Color.TRANSPARENT);
        shell.setClipChildren(false);
        shell.setClipToPadding(false);
        board = new LinearLayout(this);
        board.setClipChildren(false);
        board.setClipToPadding(false);
        board.setOrientation(LinearLayout.VERTICAL);
        board.setPadding(dp(16),dp(4),dp(16),dp(6));
        board.setBackground(KeyboardAppearance.panel(getSharedPreferences("keyboard_layout",0).getInt("panelStyle",7),
                getResources().getDisplayMetrics().density));
        if (getWindow()!=null && getWindow().getWindow()!=null)
            getWindow().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        shell.addView(board,new LinearLayout.LayoutParams(-2,-2));
        render();
        return shell;
    }

    @Override public void onStartInputView(android.view.inputmethod.EditorInfo info, boolean restarting) {
        super.onStartInputView(info,restarting);
        row=1; column=0;
        if (board!=null) render();
    }

    private int originalGravity=Gravity.BOTTOM;
    private boolean narrowWindow;
    private int keyboardWidth(){
        int w=getResources().getDisplayMetrics().widthPixels;
        int h=getResources().getDisplayMetrics().heightPixels;
        int percent=getSharedPreferences("keyboard_layout",0).getInt("height",30);
        if(percent!=30 && percent!=35 && percent!=40)percent=30;
        int rowHeight=Math.max(1,(h*percent/100-dp(10))/5);
        return Math.max(1,Math.min(w-dp(24),Math.round(rowHeight*12.5f)+dp(164)+dp(32)));
    }
    /** Keep the compositor's blur inside the keyboard window. */
    private void updateWindowBlur(int style){
        if(getWindow()==null || getWindow().getWindow()==null)return;
        android.view.Window window=getWindow().getWindow();
        boolean use=(style==13 || style==14) && android.os.Build.VERSION.SDK_INT>=31;
        if(use){
            if(!narrowWindow)originalGravity=window.getAttributes().gravity;
            narrowWindow=true;
            window.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            window.setLayout(keyboardWidth(),android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }else if(narrowWindow){
            narrowWindow=false;
            window.setGravity(originalGravity);
            window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        if(android.os.Build.VERSION.SDK_INT>=31)window.setBackgroundBlurRadius(use?dp(style==14?64:32):0);
    }
    @Override public void onFinishInputView(boolean finishingInput){
        updateWindowBlur(0);
        super.onFinishInputView(finishingInput);
    }

    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }

    private int letterUnit;
    private void render() {
        board.removeAllViews();
        keys.clear();
        android.content.SharedPreferences preferences=getSharedPreferences("keyboard_layout",0);
        int style=KeyboardAppearance.normalize(preferences.getInt("panelStyle",7));
        updateWindowBlur(style);
        board.setBackground(KeyboardAppearance.panel(style,getResources().getDisplayMetrics().density));
        board.setPadding(dp(16),dp(4),dp(16),dp(6));
        board.setWillNotDraw(false);
        String position=preferences.getString("position","right");
        int percent=preferences.getInt("height",30);
        if (percent!=35 && percent!=30 && percent!=40) percent=30;
        int screenWidth=getResources().getDisplayMetrics().widthPixels;
        int screenHeight=getResources().getDisplayMetrics().heightPixels;
        int rowCount=5;
        int rowHeight=Math.max(1,(screenHeight*percent/100-dp(10))/rowCount);
        int width=keyboardWidth();
        board.setLayoutParams(new LinearLayout.LayoutParams(width,-2));
        board.setOrientation(LinearLayout.HORIZONTAL);
        letterArea=new LinearLayout(this);
        letterArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout clipboard=new LinearLayout(this);
        clipboard.setOrientation(LinearLayout.VERTICAL);
        if ("left".equals(position)) board.addView(clipboard,new LinearLayout.LayoutParams(dp(164),-2));
        board.addView(letterArea,new LinearLayout.LayoutParams(0,-2,1));
        int separator=Math.round((width-dp(32)-dp(164))/13f);
        int letterSpace=width-dp(32)-separator-dp(164);
        letterUnit=Math.max(1,letterSpace/12-2*dp(2));
        if("left".equals(position)) board.addView(new android.widget.Space(this),1,new LinearLayout.LayoutParams(separator,1));
        else board.addView(new android.widget.Space(this),new LinearLayout.LayoutParams(separator,1));
        String[] letters = symbols
                ? new String[]{"1234567890","@#$%&-+()","!?/:;.,="}
                : russian ? new String[]{"1234567890","йцукенгшщзхъ","фывапролджэ","ячсмитьбюё"}
                : new String[]{"1234567890","qwertyuiop","asdfghjkl","zxcvbnm"};
        for (String line : letters) {
            ArrayList<String> labels=new ArrayList<>();
            for (int i=0;i<line.length();i++) {
                String key=String.valueOf(line.charAt(i));
                labels.add(shifted ? key.toUpperCase(java.util.Locale.ROOT) : key);
            }
            addRow(labels);
        }
        addRow(java.util.Arrays.asList("⇧", symbols?"АБВ":"?123", KeyboardAppearance.LANGUAGE,"Пробел","⌫","✓"));
        java.util.List<String> actions=java.util.Arrays.asList("Выделить всё","Копировать","Вырезать","Вставить");
            if (!"left".equals(position)) board.addView(clipboard,new LinearLayout.LayoutParams(dp(164),-2));
            for (String action:actions) addRow(java.util.Collections.singletonList(action),clipboard);
        row=Math.min(row,keys.size()-1);
        column=Math.min(column,keys.get(row).size()-1);
        highlight();
    }

    private void addRow(java.util.List<String> labels) {
        addRow(labels,letterArea);
    }

    private void addRow(java.util.List<String> labels, LinearLayout parent) {
        LinearLayout line=new LinearLayout(this);
        line.setGravity(Gravity.CENTER);
        int screenHeight=getResources().getDisplayMetrics().heightPixels;
        int percent=getSharedPreferences("keyboard_layout",0).getInt("height",30);
        if (percent!=35 && percent!=30 && percent!=40) percent=30;
        int rows=5;
        int keyHeight=Math.max(1,(screenHeight*percent/100-dp(10))/rows);
        if(parent!=letterArea){
            int index=parent.getChildCount(), total=keyHeight*letterArea.getChildCount();
            keyHeight=(index+1)*total/4-index*total/4;
        }
        parent.addView(line,new LinearLayout.LayoutParams(-1,keyHeight));
        ArrayList<TextView> cells=new ArrayList<>();
        keys.add(cells);
        for (String label: labels) {
            final float fontScale=.8f;
            TextView cell=new TextView(this){
                @Override protected void onDraw(android.graphics.Canvas canvas){
                    KeyboardAppearance.drawLabel(canvas,getPaint(),label,0,0,getWidth(),getHeight(),letterUnit,fontScale);
                }
            };
            cell.setContentDescription(KeyboardAppearance.LANGUAGE.equals(label)?(russian?"Сменить язык на английский":"Сменить язык на русский"):label.equals("✓")?"Готово":label);
            cell.setGravity(Gravity.CENTER);
            cell.setOnClickListener(v->type(label));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,label.equals("Пробел")?3:1);
            int gap=dp(2);
            lp.setMargins(gap,gap,gap,gap);
            line.addView(cell,lp);
            cells.add(cell);
        }
    }

    private void highlight() {
        for (int r=0;r<keys.size();r++) for (int c=0;c<keys.get(r).size();c++) {
            GradientDrawable shape=KeyboardAppearance.key(getSharedPreferences("keyboard_layout",0).getInt("panelStyle",7),
                    getResources().getDisplayMetrics().density,r==row && c==column);
            keys.get(r).get(c).setBackground(shape);
        }
    }

    private void type(String label) {
        InputConnection input=getCurrentInputConnection();
        if (input==null) return;
        switch (label) {
            case "Выделить всё": input.performContextMenuAction(android.R.id.selectAll); return;
            case "Копировать": input.performContextMenuAction(android.R.id.copy); return;
            case "Вырезать": input.performContextMenuAction(android.R.id.cut); return;
            case "Вставить": input.performContextMenuAction(android.R.id.paste); return;
            case "⇧": shifted=!shifted; render(); return;
            case "?123": case "АБВ": symbols=!symbols; shifted=false; render(); return;
            case KeyboardAppearance.LANGUAGE: russian=!russian; symbols=false; shifted=false; render(); return;
            case "⌫": input.deleteSurroundingTextInCodePoints(1,0); return;
            case "✓": sendDefaultEditorAction(true); requestHideSelf(0); return;
            case "Пробел": input.commitText(" ",1); return;
            default: input.commitText(label,1);
                if (shifted) { shifted=false; render(); }
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (keys.isEmpty() || !isInputViewShown()) return super.onKeyDown(code,event);
        int actionStart=letterArea.getChildCount();
        String position=getSharedPreferences("keyboard_layout",0).getString("position","right");
        boolean side=true;
        boolean action=side && row>=actionStart;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (action && !"left".equals(position)) { row=Math.min(actionStart-1,row-actionStart); column=keys.get(row).size()-1; }
                else if (side && "left".equals(position) && row<actionStart && column==0) { row=actionStart+Math.min(3,row); column=0; }
                else column=Math.max(0,column-1);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (action && "left".equals(position)) { row=Math.min(actionStart-1,row-actionStart); column=0; }
                else if (side && !"left".equals(position) && row<actionStart && column==keys.get(row).size()-1) { row=actionStart+Math.min(3,row); column=0; }
                else column=Math.min(keys.get(row).size()-1,column+1);
                break;
            case KeyEvent.KEYCODE_DPAD_UP: row=action?Math.max(5,row-1):Math.max(0,row-1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: row=action?Math.min(keys.size()-1,row+1):Math.min(side?actionStart-1:keys.size()-1,row+1); break;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (event.getRepeatCount()==0) keys.get(row).get(column).performClick();
                return true;
            default: return super.onKeyDown(code,event);
        }
        column=Math.min(column,keys.get(row).size()-1);
        highlight();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) {
        if (isInputViewShown() && (code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER
                || code>=KeyEvent.KEYCODE_DPAD_UP && code<=KeyEvent.KEYCODE_DPAD_RIGHT)) return true;
        return super.onKeyUp(code,event);
    }
}
