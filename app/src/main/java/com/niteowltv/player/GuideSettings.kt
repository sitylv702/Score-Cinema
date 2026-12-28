package com.niteowltv.player

import android.app.AlertDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Existing settings and channel menus open these dialogs; browsing and playback keep their layouts. */
internal object GuideSettings {
    fun open(host:PlayerActivity)=authorized(host){it.load{it.menu()}}
    fun channel(host:PlayerActivity,station:Station)=authorized(host){it.load{it.channelMenu(station)}}
    private fun authorized(host:PlayerActivity,next:(Screen)->Unit){
        FamilyRestrictions(host).authorize(host){
            val source=host.sources.getOrNull(host.active)
            if(source==null)host.message("Add a playlist first.") else next(Screen(host,source))
        }
    }

    private class Screen(val host:PlayerActivity,val source:Source){
        private var config=GuidePreferences.Config()
        private fun active()=!host.isFinishing && !host.isDestroyed && host.sources.getOrNull(host.active)==source
        private fun onOff(on:Boolean)=if(on)"On" else "Off"
        private fun minutes(value:Int)=(if(value>0)"+" else "")+value+" min"
        fun load(next:()->Unit){host.scope.launch{
            try{
                config=withContext(Dispatchers.IO){GuidePreferences.reload(host,source)}
                if(active())next()
            }catch(e:CancellationException){throw e}catch(_:Exception){if(active())host.message("Saved EPG corrections could not be opened. They have been retained.")}
        }}
        private fun save(next:GuidePreferences.Config,refreshNow:Boolean=true,after:()->Unit={menu()}){host.scope.launch{
            if(!active())return@launch
            if(next==config){after();return@launch}
            val previous=config
            val policyOnly=next.copy(automatic=previous.automatic,refreshHours=previous.refreshHours)==previous
            try{
                config=withContext(Dispatchers.IO){
                    GuidePreferences.put(host,source,next).also{
                        if(policyOnly)GuideSync.policyChanged(host,source,previous.revision)
                        else GuideSync.invalidate(host,source)
                    }
                }
                if(!active())return@launch
                host.message(when{
                    policyOnly->"Guide care setting saved. Existing listings are kept."
                    !refreshNow->"Saved. Listing data will update on the next guide refresh."
                    else->"Saved. Updating guide information…"
                })
                after()
                if(policyOnly || !refreshNow)return@launch
                try{GuideSync.refresh(host,source).await()}
                catch(e:CancellationException){throw e}
                catch(_:Exception){if(active())host.message("Your corrections are saved.\n"+GuideSync.failureMessage(source))}
            }catch(e:CancellationException){throw e}catch(_:Exception){
                if(active()){host.message("Could not save these corrections, or another screen changed them. Reopen EPG Sync & Repair.")}
            }
        }}
        fun menu(){
            if(!active())return
            host.choices("EPG Sync & Repair",listOf(
                "Fix missing listings / refresh guides",
                "Guardian guide care · ${onOff(config.automatic)}",
                "Refresh interval · ${config.refreshHours} hours",
                "Match unique channel names · ${onOff(config.matchNames)}",
                "Use backup guides · ${onOff(config.fallbackEnabled)}",
                "Backup XMLTV sources · ${config.extraSources.size}",
                "Channel mapping & time corrections",
                "Global time correction · ${minutes(config.offsetMinutes)}",
                "Coverage & diagnostics"
            )){index->if(active())when(index){
                0->refresh()
                1->save(config.copy(automatic=!config.automatic))
                2->{val hours=listOf(3,6,12,24);host.choices("Automatic refresh interval",hours.map{"Every $it hours"}){save(config.copy(refreshHours=hours[it]))}}
                3->save(config.copy(matchNames=!config.matchNames))
                4->save(config.copy(fallbackEnabled=!config.fallbackEnabled),refreshNow=!config.fallbackEnabled)
                5->sources()
                6->stations()
                7->offset("Global time correction",config.offsetMinutes,false){save(config.copy(offsetMinutes=it))}
                8->diagnostics()
            }}
        }

        private fun refresh(after:(()->Unit)?=null){
            if(!active())return
            val dialog=AlertDialog.Builder(host).setTitle("EPG Sync & Repair")
                .setMessage("Checking the provider and your enabled backup guides…\nPlayback can continue.")
                .setPositiveButton("Close",null).show()
            host.scope.launch{
                try{
                    val refreshed=GuideSync.refresh(host,source).await()
                    if(!active())return@launch
                    if(after!=null){dialog.dismiss();after()}
                    else{
                        val value=withContext(Dispatchers.IO){GuideSync.diagnostics(host,source)}
                        val text=GuideSync.refreshSummary(source,refreshed)+"\n${value.withCurrent} of ${value.total} channels have a current listing."
                        if(dialog.isShowing)dialog.setMessage(text) else host.message(text)
                    }
                }catch(e:CancellationException){dialog.dismiss();throw e}catch(_:Exception){
                    if(active()){
                        val message=GuideSync.failureMessage(source)
                        if(after!=null && GuideSync.catalogs(source).any{it.channels.isNotEmpty()}){
                            dialog.dismiss();host.message(message);after()
                        }else if(dialog.isShowing)dialog.setMessage(message) else host.message(message)
                    }
                }
            }
        }

        private fun sources(){
            if(!active())return
            val labels=config.extraSources.map{"${it.name} · ${onOff(it.enabled)}"}+"Add XMLTV source"
            host.choices("Backup guides · priority order",labels){i->
                if(i==config.extraSources.size)sourceForm(null) else sourceMenu(config.extraSources[i])
            }
        }
        private fun sourceMenu(item:GuidePreferences.ExtraSource){
            host.choices(item.name,listOf("Edit source",if(item.enabled)"Disable source" else "Enable source","Move earlier in priority","Remove source")){index->when(index){
                0->sourceForm(item)
                1->save(config.copy(extraSources=config.extraSources.map{if(it.id==item.id)it.copy(enabled=!it.enabled) else it}),refreshNow=!item.enabled){sources()}
                2->{val list=config.extraSources.toMutableList();val i=list.indexOfFirst{it.id==item.id};if(i>0){list.removeAt(i);list.add(i-1,item);save(config.copy(extraSources=list)){sources()}}else{host.message("This is already the first backup guide.");sources()}}
                3->AlertDialog.Builder(host).setTitle("Remove ${item.name}?")
                    .setMessage("Channels assigned specifically to this source will have listings disabled until you choose another guide.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->
                        val rules=config.mappings.mapValues{(_,rule)->if(rule.sourceId==item.id)GuidePreferences.Mapping(offsetMinutes=rule.offsetMinutes,disabled=true) else rule}
                        save(config.copy(extraSources=config.extraSources.filterNot{it.id==item.id},mappings=rules),refreshNow=false){sources()}
                    }.show()
            }}
        }
        private fun sourceForm(item:GuidePreferences.ExtraSource?){
            val column=host.box().apply{setPadding(host.dp(16),host.dp(4),host.dp(16),host.dp(8))}
            val name=EditText(host).apply{hint="Source name";isSingleLine=true;setText(item?.name.orEmpty())}
            val url=EditText(host).apply{hint="XMLTV URL (https://…)";isSingleLine=true;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI;setText(item?.url.orEmpty())}
            column.addView(name);column.addView(url)
            column.addView(host.label("Use a guide you already have access to. Source URLs stay private on this device.",13f))
            val dialog=AlertDialog.Builder(host).setTitle(if(item==null)"Add backup XMLTV" else "Edit backup XMLTV")
                .setView(ScrollView(host).apply{addView(column)}).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val address=url.text.toString().trim()
                if(!GuidePreferences.validUrl(address)){url.error="Enter a complete http:// or https:// XMLTV URL";return@setOnClickListener}
                if(config.extraSources.any{it.id!=item?.id && it.url==address}){url.error="This guide is already configured";return@setOnClickListener}
                val value=GuidePreferences.ExtraSource(item?.id?:UUID.randomUUID().toString(),name.text.toString().trim().ifBlank{"Backup guide"},address,item?.enabled?:true)
                dialog.dismiss()
                val updated=if(item==null)config.extraSources+value else config.extraSources.map{if(it.id==item.id)value else it}
                save(config.copy(extraSources=updated),refreshNow=value.enabled){sources()}
            }
        }

        private fun stations(){host.scope.launch{
            try{
                val rows=withContext(Dispatchers.IO){
                    val feed=Feeds.lastKnown(source)?:PlaylistCache.forBrowse(host,source)?:Feeds.openLineup(source)
                    GuideSync.remember(source,feed);feed.channels
                }
                if(active())picker("Choose a channel",rows,{it.name+"\n"+it.group+(if(it.number.isNotBlank())" · Ch. ${it.number}" else "")},{it.name+" "+it.guideName+" "+it.id+" "+it.group},::channelMenu)
            }catch(e:CancellationException){throw e}catch(_:Exception){if(active())host.message("Could not open the active playlist. Open Live TV, then try again.")}
        }}
        fun channelMenu(station:Station){
            if(!active())return
            val rule=config.mappings[station.key]?:GuidePreferences.Mapping()
            val assignmentLabel=when{rule.disabled->"Disabled";rule.sourceId.isBlank()->"Automatic";else->rule.channelId}
            host.choices(station.name,listOf("Guide assignment · $assignmentLabel","Time correction · ${minutes(rule.offsetMinutes)}",
                if(rule.disabled)"Enable listings" else "Disable incorrect listings","Reset this channel to automatic","Refresh guides")){index->when(index){
                0->assignment(station,rule)
                1->offset("${station.name} · time correction",rule.offsetMinutes,true){putRule(station,rule.copy(offsetMinutes=it))}
                2->putRule(station,rule.copy(disabled=!rule.disabled))
                3->save(config.copy(mappings=config.mappings-station.key)){channelMenu(station)}
                4->refresh()
            }}
        }
        private fun putRule(station:Station,rule:GuidePreferences.Mapping)=
            save(config.copy(mappings=config.mappings+(station.key to rule))){channelMenu(station)}
        private fun assignment(station:Station,rule:GuidePreferences.Mapping){
            val options=listOf(GuidePreferences.PRIMARY to "Provider guide")+config.extraSources.filter{it.enabled}.map{it.id to it.name}
            host.choices("Guide source for ${station.name}",listOf("Automatic matching")+options.map{it.second}){index->
                if(index==0)putRule(station,rule.copy(sourceId="",channelId="",disabled=false))
                else{
                    val selected=options[index-1]
                    host.scope.launch{
                        val rows=withContext(Dispatchers.Default){
                            GuideSync.catalogs(source).firstOrNull{it.id==selected.first}?.channels?.entries?.map{it.key to it.value}.orEmpty()
                        }
                        if(!active())return@launch
                        if(rows.isEmpty()){
                            host.choices("${selected.second} · channel IDs",listOf("Refresh guide channel list","Enter exact XMLTV ID")){if(it==0)refresh{assignment(station,rule)} else manualId(station,rule,selected.first)}
                        }else{
                            host.choices(selected.second,listOf("Search guide channels","Enter exact XMLTV ID")){i->
                                if(i==1)manualId(station,rule,selected.first)
                                else picker("Match ${station.name}",rows,{it.second.firstOrNull().orEmpty().ifBlank{it.first}+"\n"+it.first},{it.first+" "+it.second.joinToString(" ")}){row->
                                    putRule(station,rule.copy(sourceId=selected.first,channelId=row.first,disabled=false))
                                }
                            }
                        }
                    }
                }
            }
        }
        private fun manualId(station:Station,rule:GuidePreferences.Mapping,sourceId:String){
            val input=EditText(host).apply{hint="Exact XMLTV channel ID";isSingleLine=true;setText(if(rule.sourceId==sourceId)rule.channelId else "")}
            val dialog=AlertDialog.Builder(host).setTitle("Assign ${station.name}").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val id=input.text.toString().trim()
                if(id.isBlank() || id.length>512){input.error="Enter the channel ID from this guide";return@setOnClickListener}
                dialog.dismiss();putRule(station,rule.copy(sourceId=sourceId,channelId=id,disabled=false))
            }
        }
        private fun offset(title:String,current:Int,channel:Boolean,save:(Int)->Unit){
            val column=host.box().apply{setPadding(host.dp(16),0,host.dp(16),0)}
            column.addView(host.label("Pacific Time adjusts for daylight saving automatically. A positive correction moves listings later; +60 means one hour later."+(if(channel)" This is added to the global correction." else " Leave at 0 when provider timestamps are correct."),14f))
            val input=EditText(host).apply{inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED;isSingleLine=true;hint="Minutes";setText(current.toString())}
            column.addView(input)
            val dialog=AlertDialog.Builder(host).setTitle(title).setView(column).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val value=input.text.toString().trim().toIntOrNull()
                if(value==null || value !in -1440..1440){input.error="Enter minutes from -1440 to 1440";return@setOnClickListener}
                dialog.dismiss();save(value)
            }
        }
        private fun diagnostics(){host.scope.launch{
            try{
                val d=withContext(Dispatchers.IO){GuideSync.diagnostics(host,source)}
                if(!active())return@launch
                val percent=if(d.total==0)0 else d.withCurrent*100/d.total
                val time=if(d.updated==0L)"Not refreshed yet" else SimpleDateFormat("EEE, MMM d · h:mm a z",Locale.US).apply{timeZone=GuideReader.vegas}.format(Date(d.updated))
                val text="Current listing coverage: ${d.withCurrent}/${d.total} ($percent%)\nChannels with listings: ${d.matched}\nAmbiguous or conflicting matches: ${d.ambiguous}\nLast program update: $time"+
                    "\n\nLast download:\nGuide channel IDs: ${d.xmlChannels}\nProgram records: ${d.xmlPrograms}\nCandidate program records: ${d.relevantPrograms}\nUsable program records: ${d.usablePrograms}"+
                    (if(d.error!=null)"\n\n${d.error}" else "")+
                    "\n\nOnly your provider and enabled backup guides are checked. If a regional feed differs or the stream is delayed, use Channel mapping & time corrections."
                AlertDialog.Builder(host).setTitle("EPG diagnostics").setMessage(text).setPositiveButton("Close",null).setNeutralButton("Fix missing listings"){_,_->refresh()}.show()
            }catch(e:CancellationException){throw e}catch(_:Exception){if(active())host.message("Guide diagnostics are temporarily unavailable.")}
        }}

        /** ListView recycles rows; filtering runs off the UI thread and searches the complete list. */
        private fun <T> picker(title:String,all:List<T>,label:(T)->String,search:(T)->String,choose:(T)->Unit){
            var visible=all;var filter:Job?=null
            val field=EditText(host).apply{hint="Search channels";isSingleLine=true}
            val list=ListView(host).apply{isFocusable=true;setSelector(R.drawable.elite_control)}
            val adapter=LiveRows({visible.size}){i,old->(old as? TextView?:host.label("",15f)).apply{text=label(visible[i]);minHeight=host.dp(56);maxLines=3}}
            list.adapter=adapter
            val column=host.box().apply{setPadding(host.dp(12),0,host.dp(12),0);addView(field);addView(list,LinearLayout.LayoutParams(-1,host.dp(if(host.isHandheld())300 else 330)))}
            val dialog=AlertDialog.Builder(host).setTitle(title).setView(column).setNegativeButton("Cancel",null).create()
            field.addTextChangedListener(object:TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
                override fun afterTextChanged(s:Editable?){
                    val term=s?.toString().orEmpty().trim();filter?.cancel()
                    filter=host.scope.launch{delay(140)
                        val result=withContext(Dispatchers.Default){if(term.isEmpty())all else all.filter{search(it).contains(term,true)}}
                        if(dialog.isShowing && active()){visible=result;adapter.notifyDataSetChanged()}
                    }
                }
            })
            list.setOnItemClickListener{_,_,i,_->visible.getOrNull(i)?.let{dialog.dismiss();if(active())choose(it)}}
            dialog.setOnDismissListener{filter?.cancel()};dialog.show()
            if(all.isNotEmpty())list.requestFocus() else field.requestFocus()
        }
    }
}
