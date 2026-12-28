package com.niteowltv.player

import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** One anchored picker. Only the existing shortcut strip is limited to pinned leagues. */
internal class EliteLeagueMenu(private val home:EliteHome,private val select:(String)->Unit) {
    private val anchor=home.control("Leagues  ▾"){open()}.apply{
        setPadding(px(6),0,px(6),0)
        setTextSize(0,px(if(home.mobile)13 else 12).toFloat())
    }
    val button:TextView get()=anchor
    private val chosen get()=home.chosen
    private var popup:ListPopupWindow?=null
    private fun px(n:Int)=home.px(n)
    private fun label(id:String)=when(id){
        LEAGUES,TEAMS->id
        "NCAA Basketball"->"College Basketball"
        else ->LeagueDirectory.label(id)
    }
    fun display(id:String){
        val name=when(id){
            SportsFollows.ALL->"All Leagues"
            "NCAA Football"->"College FB"
            "NCAA Basketball"->"College BB"
            "NCAA Men"->"NCAA Men"
            "NCAA Women"->"NCAA Women"
            else->label(id)
        }
        val room=px(158)-anchor.paddingLeft-anchor.paddingRight-anchor.paint.measureText("  ▾")
        anchor.text=android.text.TextUtils.ellipsize(name,anchor.paint,room,android.text.TextUtils.TruncateAt.END).toString()+"  ▾"
        anchor.contentDescription="Choose league, "+label(id)+", selected"
    }
    fun dismiss(){popup?.dismiss()}
    private fun open(){
        if(popup!=null || !anchor.isAttachedToWindow)return
        val favorites=home.hub.pins.leagues
        val choices=options(home.events,favorites,chosen)
        val rowHeight=px(if(home.mobile)48 else 36)
        val frame=Rect().also{anchor.getWindowVisibleDisplayFrame(it)}
        val bounds=IntArray(2).also{anchor.getLocationOnScreen(it)}
        val space=maxOf(bounds[1]-frame.top,frame.bottom-bounds[1]-anchor.height)
        val menu=ListPopupWindow(home.host)
        menu.anchorView=anchor
        menu.isModal=true
        menu.inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
        menu.width=minOf(px(294),frame.width()-px(14)).coerceAtLeast(anchor.width)
        menu.height=minOf(rowHeight*8,space-px(6)).coerceAtLeast(rowHeight)
        menu.setBackgroundDrawable(HomeGold.surface(home))
        val index=choices.indexOf(chosen)
        var cursor=if(home.mobile)-1 else index
        menu.setListSelector(ColorDrawable(0))
        menu.setAdapter(object:BaseAdapter(){
            override fun getCount()=choices.size
            override fun getItem(position:Int)=choices[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View{
                val row=convertView as? TextView ?: home.line("",if(home.mobile)15 else 14).apply{
                    layoutParams=AbsListView.LayoutParams(-1,rowHeight)
                    setPadding(px(12),0,px(10),0)
                    gravity=Gravity.CENTER_VERTICAL or Gravity.START
                }
                val id=choices[position]
                row.setBackgroundColor(if(position==cursor)0x52d9ac6c else 0)
                row.text=(if(id==chosen)"✓  " else "")+(if(id in favorites)"★  " else "")+label(id)
                row.contentDescription=label(id)+(if(id in favorites)", favorite" else "")+(if(id==chosen)", selected" else "")
                return row
            }
        })
        menu.setOnItemClickListener{_,_,index,_->
            select(choices[index])
            menu.dismiss()
        }
        menu.setOnDismissListener{
            popup=null
            if(anchor.isAttachedToWindow && (!home.mobile || !anchor.isInTouchMode))anchor.requestFocus()
        }
        popup=menu
        menu.show()
        menu.listView?.apply{
            tag="elite-league-options"
            choiceMode=ListView.CHOICE_MODE_SINGLE
            setItemChecked(index,true)
            // Android can leave a modal ListView in touch mode after opening with a
            // remote. Keep key movement independent of its nullable selectedItem.
            setOnKeyListener{_,key,event->
                val step=when(key){
                    KeyEvent.KEYCODE_DPAD_UP -> -1
                    KeyEvent.KEYCODE_DPAD_DOWN -> 1
                    KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER -> 0
                    else -> return@setOnKeyListener false
                }
                val current=cursor.takeIf{it>=0}?:index
                if(step==0){
                    if(event.action==KeyEvent.ACTION_UP && !event.isCanceled){select(choices[current]);menu.dismiss()}
                }else if(event.action==KeyEvent.ACTION_DOWN){
                    cursor=(current+step).coerceIn(0,choices.lastIndex)
                    val row=getChildAt(cursor-firstVisiblePosition)
                    invalidateViews()
                    if(row==null || row.top<0 || row.bottom>height)
                        setSelectionFromTop(cursor,if(step<0)0 else (height-rowHeight).coerceAtLeast(0))
                }
                true
            }
        }
        menu.setSelection(index)
    }
    companion object {
        const val LEAGUES="Favorite Leagues"
        const val TEAMS="Favorite Teams"
        fun restore(s:String)=when(s){
            "Following Leagues"->LEAGUES
            "Following Teams","Following","My Teams"->TEAMS
            else->SportsFollows.leagueId(s)
        }
        fun options(events:List<HomeEvent>,favorites:Set<String>,chosen:String)=
            (listOf(SportsFollows.ALL,LEAGUES,TEAMS)+favorites.sorted()+
                ScheduleSports.choices(events)+chosen).filter{it.isNotBlank() && it!=ScheduleSports.ALL}.distinct()
        fun filter(events:List<HomeEvent>,pins:SportsFollows.Selections,chosen:String):List<HomeEvent>{
            val now=System.currentTimeMillis()
            val visible=events.filter{EliteHighlights.eligible(it,now) || GameFinish.recent(it.game,now)}
            when(chosen){
                LEAGUES->return pins.filter(visible,chosen,now)
                TEAMS->return pins.rank(visible.filter(pins::team))
                SportsFollows.FOLLOW,SportsFollows.ALL->return pins.filter(visible,chosen,now)
            }
            return pins.filter(visible,SportsFollows.ALL,now).filter{e->
                pins.accepts(chosen,e) || when(chosen){
                    "Boxing" -> EliteHighlights.fightGroup(e)=="BOXING"
                    "UFC" -> EliteHighlights.fightGroup(e)=="UFC"
                    "UFC / MMA" -> EliteHighlights.fightGroup(e) in listOf("UFC","MMA")
                    else -> false
                }
            }
        }
    }
}
