package com.niteowltv.player

import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowManager
import android.widget.*
import kotlinx.coroutines.*

internal class MultiPicker(private val host:PlayerActivity, private val slot:Int,private val select:(Station)->Boolean){
    private val all=host.lineup.channels
    private val groups=host.groupsMap()
    private val provider=sourceKey(host.sources[host.active])
    private val prefix="multi-picker-$provider"
    private val names=listOf("All Channels","Favorites","Recent Channels","Local")+groups.keys.filter{it.startsWith("› ")}
    private var group=host.pref.getString(prefix,names.first()).takeIf{it in names}?:names.first()
    private val category=Button(host)
    private val search=EditText(host)
    private val list=ListView(host)
    private val empty=TextView(host)
    private var shown=emptyList<Station>()
    private var request:Job?=null
    private var valid=false
    private lateinit var dialog:AlertDialog
    private val rows=LiveRows({shown.size}){n,old->
        (old as? LinearLayout?:LinearLayout(host).apply{
            minimumHeight=host.dp(42);gravity=Gravity.CENTER_VERTICAL
            addView(ImageView(host).apply{scaleType=ImageView.ScaleType.FIT_CENTER},host.dp(42),host.dp(34))
            addView(host.label("",15f).apply{gravity=Gravity.CENTER;setTextColor(EliteMetal.gold)},host.dp(54),-2)
            addView(host.label("",16f),LinearLayout.LayoutParams(0,-2,1f))
        }).apply{val s=shown[n];host.logoLoader.bind(getChildAt(0) as ImageView,s.logo,SportsMarks.forOptionalStation(s))
            (getChildAt(1) as TextView).text=s.number;(getChildAt(2) as TextView).text=s.name;contentDescription=s.number+" "+s.name}
    }
    private fun save(){
        if(!valid || search.text.isNotEmpty() || shown.isEmpty())return
        host.pref.edit().putInt("$prefix-$group-top",list.firstVisiblePosition)
            .putInt("$prefix-$group-offset",list.getChildAt(0)?.top?:0)
            .putInt("$prefix-$group-pos",list.selectedItemPosition).apply()
    }
    private fun update(){
        request?.cancel();valid=false
        category.text=group.removePrefix("› ")+"  ▾"
        val query=search.text.toString().trim()
        val selectedGroup=group
        val preferred=host.pref.getString("market-name","").orEmpty()
        val identities=host.guideNames
        request=host.scope.launch{
            val stations=withContext(Dispatchers.Default){
                val base=when(selectedGroup){
                    "All Channels"->all
                    "Local"->LocalMarket.channels(host.applicationContext,all,preferred,identities)
                    "Recent Channels"->groups["Recently watched"].orEmpty()
                    else->groups[selectedGroup].orEmpty()
                }
                matching(base,query)
            }
            if(!dialog.isShowing)return@launch
            shown=stations;valid=true;rows.notifyDataSetChanged()
            empty.text=if(stations.isEmpty())"No matching channels" else ""
            empty.visibility=if(stations.isEmpty())android.view.View.VISIBLE else android.view.View.GONE
            val top=if(query.isEmpty())host.pref.getInt("$prefix-$group-top",0).coerceIn(0,(stations.size-1).coerceAtLeast(0)) else 0
            val offset=if(query.isEmpty())host.pref.getInt("$prefix-$group-offset",0) else 0
            val pos=if(query.isEmpty() && !list.isInTouchMode)host.pref.getInt("$prefix-$group-pos",-1) else -1
            if(pos in top until stations.size && pos-top<30)list.setSelectionFromTop(pos,offset+(pos-top)*host.dp(40))
            else list.setSelectionFromTop(top,offset)
        }
    }
    fun open(closed:()->Unit){
        category.background=CommandFinish.focus(host);category.setTextColor(Color.WHITE);category.isAllCaps=false
        search.background=CommandFinish.focus(host);search.setTextColor(Color.WHITE);search.setHintTextColor(EliteMetal.gray)
        search.setPadding(host.dp(12),0,host.dp(8),0);search.minHeight=host.dp(44);list.selector=liveFocus()
        val col=LinearLayout(host).apply{orientation=1}
        category.setOnClickListener{
            PremiumMenu.categories(host,names.map{it.removePrefix("› ")},group.removePrefix("› ")){i->
                save();group=names[i];host.pref.edit().putString(prefix,group).apply()
                update();list.requestFocus()
            }
        }
        search.hint="Search by channel name or number";search.isSingleLine=true
        col.addView(category);col.addView(search);col.addView(empty);col.addView(list,-1,host.dp(if(host.portrait)320 else 200))
        list.adapter=rows
        list.setOnItemClickListener{_,_,n,_->if(valid)shown.getOrNull(n)?.let{if(select(it))dialog.dismiss()}}
        dialog=AlertDialog.Builder(host).setCustomTitle(PremiumMenu.heading(host,"Choose Channel for Screen ${slot+1}")).setView(col).setNegativeButton("Cancel",null).create()
        dialog.setOnDismissListener{request?.cancel();save();closed()}
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show();list.requestFocus()
        search.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){if(s.isNullOrEmpty())save()}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){update()}
            override fun afterTextChanged(e:Editable?){}
        })
        update()
    }
    companion object{
        fun matching(base:List<Station>,query:String)=if(query.isBlank())base else base.filter{it.number.startsWith(query) || it.name.contains(query,true)}
    }
}
