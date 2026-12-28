package android.content

/** JVM-only storage adapter: production GuidePreferences is compiled unmodified. */
interface SharedPreferences {
    fun getString(key:String,default:String?):String?
    fun edit():Editor
    interface Editor {fun putString(key:String,value:String):Editor;fun remove(key:String):Editor;fun commit():Boolean}
}
class MemoryPreferences:SharedPreferences {
    val values=mutableMapOf<String,String>()
    var failNextCommit=false
    override fun getString(key:String,default:String?)=values[key]?:default
    override fun edit()=object:SharedPreferences.Editor {
        private val pending=mutableMapOf<String,String>()
        private val removed=mutableSetOf<String>()
        override fun putString(key:String,value:String):SharedPreferences.Editor{pending[key]=value;return this}
        override fun remove(key:String):SharedPreferences.Editor{removed.add(key);return this}
        override fun commit():Boolean{
            removed.forEach{values.remove(it)};values.putAll(pending)
            if(failNextCommit){failNextCommit=false;return false}
            return true
        }
    }
}
open class Context(val db:MemoryPreferences=MemoryPreferences()){
    val applicationContext:Context get()=this
    fun getSharedPreferences(name:String,mode:Int):SharedPreferences=db
    companion object {const val MODE_PRIVATE=0}
}
