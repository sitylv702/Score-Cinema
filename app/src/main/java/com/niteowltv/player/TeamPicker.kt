package com.niteowltv.player

import android.app.AlertDialog
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import kotlinx.coroutines.*

/** Same league controls in the picker and the Director dashboard. */
internal class LeagueChoices(private val a:NightScreen,initial:String,private val changed:(String)->Unit):LinearLayout(a){
    var current=initial.takeIf{it in LeagueDirectory.leagues}?:"NFL"
        private set
    private val sport=a.action(""){select(true)}
    private val league=a.action(""){select(false)}
    init{
        gravity=Gravity.CENTER_VERTICAL
        addView(sport,LinearLayout.LayoutParams(0,-1,0.82f).apply{marginEnd=a.dp(5)})
        addView(league,LinearLayout.LayoutParams(0,-1,1.18f))
        sport.tag="sport";league.tag="league"
        for(b in listOf(sport,league)){b.background=CommandFinish.focus(a);b.textSize=14f;b.maxLines=2;b.setPadding(a.dp(4),0,a.dp(4),0)}
        labels()
    }
    private fun labels(){
        sport.text=Scoreboards.sport(current)+"  ▾"
        league.text=LeagueDirectory.label(current)+"  ▾"
        sport.contentDescription="Sport, "+sport.text
        league.contentDescription="League, "+league.text
    }
    fun choose(l:String){
        if(l==current || l !in LeagueDirectory.leagues)return
        current=l;labels();changed(l)
    }
    private fun select(sports:Boolean){
        val by=LeagueDirectory.bySport
        val now=Scoreboards.sport(current)
        val names=if(sports)by.keys.toList() else by.getValue(now)
        val anchor=if(sports)sport else league
        val popup=ListPopupWindow(a)
        popup.anchorView=anchor;popup.isModal=true
        popup.width=maxOf(anchor.width,a.dp(240)).coerceAtMost(a.resources.displayMetrics.widthPixels-a.dp(24))
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(a.ink))
        popup.setAdapter(LiveRows({names.size}){i,old->
            (old as? TextView?:a.label("",15f)).apply{
                setPadding(a.dp(14),a.dp(8),a.dp(8),a.dp(8));minHeight=a.dp(48)
                text=if(sports)names[i] else LeagueDirectory.label(names[i])
            }
        })
        popup.setOnItemClickListener{_,_,i,_->
            popup.dismiss()
            if(!sports)choose(names[i]) else if(names[i]!=now)choose(by.getValue(names[i]).first())
        }
        popup.show();popup.listView?.apply{selector=CommandFinish.focus(a,true);setDrawSelectorOnTop(true)}
        popup.setSelection(names.indexOf(if(sports)now else current))
    }
}

internal class TeamPicker(private val a:NightScreen,private val follows:SportsFollows,
        private val scope:CoroutineScope,private val logos:LogoLoader,private val change:()->Unit) {
    private val prefs=a.getSharedPreferences("player",0)
    private val query=EditText(a).apply{
        hint="Search teams";setSingleLine();setTextColor(Color.WHITE);setHintTextColor(a.muted);textSize=15f
        imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        background=CommandFinish.focus(a);setPadding(a.dp(10),0,a.dp(6),0)
    }
    private val only=CheckBox(a).apply{text="My Favorites";setTextColor(Color.WHITE);textSize=14f;background=CommandFinish.focus(a)}
    private val count=a.label("",14f)
    private val list=ListView(a).apply{selector=CommandFinish.focus(a,true);setDrawSelectorOnTop(true);dividerHeight=a.dp(2)}
    private var available=emptyList<Side>()
    private var rows=emptyList<Side>()
    private var state=""
    private var task:Job?=null
    private lateinit var choices:LeagueChoices
    private val adapter=LiveRows({rows.size}){i,old->
        val side=rows[i]
        val row=old as? LinearLayout?:a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL;minimumHeight=a.dp(52)
            addView(ImageView(a),a.dp(43),a.dp(36))
            addView(a.label("",15f),LinearLayout.LayoutParams(0,-2,1f))
            addView(a.label("",21f).apply{gravity=Gravity.CENTER},a.dp(42),a.dp(42))
        }
        logos.bind(row.getChildAt(0) as ImageView,side.logo)
        val selected=pins.has(choices.current,side)
        (row.getChildAt(1) as TextView).text=side.name
        (row.getChildAt(2) as TextView).text=if(selected)"★" else "☆"
        row.contentDescription=side.name+if(selected)", selected" else ", not selected"
        row
    }
    private var pins=follows.summary()
    private fun filter(reset:Boolean){
        pins=follows.summary()
        val l=choices.current
        rows=pins.matches(l,LeagueDirectory.sorted(available+follows.saved(l)),query.text.toString(),only.isChecked)
        count.text=listOf("${pins.count} selected",if(rows.isEmpty() && state.isEmpty())"No matches" else "${rows.size} shown",state)
            .filter(String::isNotBlank).joinToString("  ·  ")
        adapter.notifyDataSetChanged()
        if(reset)list.setSelection(0)
    }
    private fun load(l:String){
        task?.cancel();available=emptyList();state="Loading…"
        prefs.edit().putString("team-picker-league",l).apply()
        filter(true)
        task=scope.launch{
            LeagueDirectory.read(a,l){teams,old->
                if(choices.current==l && isActive){
                    available=teams
                    state=when{teams.isEmpty()->"Directory unavailable";old->"Cached";else->""}
                    filter(false)
                }
            }
        }
    }
    fun show(start:String?=null){
        choices=LeagueChoices(a,start?:prefs.getString("team-picker-league",null)?:prefs.getString("director-league",null)?:"NFL"){l->
            query.text.clear();load(l)
        }
        list.adapter=adapter
        list.setOnItemClickListener{_,_,i,_->
            val team=rows.getOrNull(i)?:return@setOnItemClickListener
            follows.team(choices.current,team,!pins.has(choices.current,team))
            filter(false);change()
        }
        query.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
            override fun afterTextChanged(s:Editable?){filter(true)}
        })
        only.setOnCheckedChangeListener{_,_->filter(true)}
        val screen=a.resources.displayMetrics
        val col=a.box().apply{
            background=CommandFinish.panel(resources.displayMetrics.density,true);setPadding(a.dp(12),a.dp(6),a.dp(12),a.dp(6))
            addView(choices,-1,a.dp(49))
            addView(a.box(false).apply{
                addView(query,LinearLayout.LayoutParams(0,-1,1f));addView(only,-2,-1)
            },-1,a.dp(48))
            addView(count,-1,-2)
            addView(list,LinearLayout.LayoutParams(-1,0,1f))
        }
        val d=AlertDialog.Builder(a).setView(col).create()
        val done=a.action("Done"){d.dismiss()}.apply{background=CommandFinish.focus(a)}
        col.addView(a.box(false).apply{
            addView(a.label("Favorite Teams",17f),LinearLayout.LayoutParams(0,-1,1f))
            addView(done,-2,-1)
        },0,LinearLayout.LayoutParams(-1,a.dp(48)))
        d.setOnDismissListener{task?.cancel()}
        d.show();d.window?.apply{
            setLayout(minOf(a.dp(620),(screen.widthPixels*.96f).toInt()),(screen.heightPixels*.93f).toInt())
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        choices.requestFocus();load(choices.current)
    }
}
