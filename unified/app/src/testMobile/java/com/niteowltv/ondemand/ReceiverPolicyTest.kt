package com.niteowltv.ondemand

import org.junit.Test
import org.junit.Assert.*
import java.net.DatagramPacket

class ReceiverPolicyTest {
 @Test fun discoveryMessage(){
   val m="HTTP/1.1 200 OK\r\nsT: urn:schemas-upnp-org:device:MediaRenderer:1\r\nLOCATION: http://192.168.1.25/desc.xml\r\n\r\n".toByteArray()
   val fields=LinkNetwork.headers(DatagramPacket(m,m.size))
   assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1",fields["st"])
   assertEquals("http://192.168.1.25/desc.xml",fields["location"])
 }
 @Test fun renderer(){
   val root=DlnaLink.parse("<root><device><friendlyName>TV</friendlyName></device></root>".toByteArray())
   assertEquals("TV",root.getElementsByTagName("friendlyName").item(0).textContent)
   assertTrue(DlnaLink.compatible("http-get:*:video/mp4:*","video/mp4"))
   assertFalse(DlnaLink.compatible("http-get:*:video/mp4:*","video/webm"))
   assertEquals(7322000L,DlnaLink.millis(DlnaLink.time(7322000L)))
 }
}
