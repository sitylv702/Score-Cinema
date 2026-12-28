package android.net
class Uri private constructor(private val value:java.net.URI){
    val host:String? get()=value.host
    companion object {fun parse(value:String)=Uri(java.net.URI(value))}
}
