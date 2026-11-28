package de.moeller.obd.ddt

import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Reader
import kotlin.math.ceil

/** Liest Steuergeräte-Beschreibungen im DDT2000-XML- oder DDT4All-JSON-Format. */
object DdtParser {

    fun parse(id: String, text: String): DdtEcu {
        val t = text.trimStart()
        return if (t.startsWith("{")) parseJson(id, t) else parseXml(id, t.reader())
    }

    private fun num(s: String?): Double? = s?.replace(',', '.')?.trim()?.toDoubleOrNull()

    private fun hexId(dec: String?): String =
        dec?.trim()?.toLongOrNull()?.let { java.lang.Long.toHexString(it).uppercase() } ?: ""

    // ---------------- XML (DDT2000) ----------------

    fun parseXml(id: String, reader: Reader): DdtEcu {
        val f = XmlPullParserFactory.newInstance()
        f.isNamespaceAware = false
        val p = f.newPullParser()
        p.setInput(reader)

        val stack = ArrayList<String>()
        var ecuName = ""
        var protocol = ""
        var sendId = ""
        var recvId = ""
        var endian = ""
        var address = ""
        val requests = mutableListOf<DdtRequest>()
        val datas = LinkedHashMap<String, DdtData>()

        // Aktuelle Anfrage
        var reqName: String? = null
        var reqSent = ""
        var reqMin = 0
        var reqManual = false
        var reqReceived = mutableListOf<DdtItem>()
        var reqSendItems = mutableListOf<DdtItem>()

        // Aktuelle Datendefinition
        var dName: String? = null
        var dDesc = ""
        var dBits = 8
        var dBytes = 1
        var dScaled = false
        var dSigned = false
        var dAscii = false
        var dStep = 1.0
        var dOffset = 0.0
        var dDiv = 1.0
        var dFormat = ""
        var dUnit = ""
        var dLists = LinkedHashMap<Int, String>()

        var text = StringBuilder()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = p.name
                    val parent = stack.lastOrNull()
                    text = StringBuilder()
                    when (name) {
                        "Target" -> if (ecuName.isEmpty()) ecuName = p.getAttributeValue(null, "Name") ?: ""
                        "Function" -> if (address.isEmpty()) {
                            p.getAttributeValue(null, "Address")?.trim()?.toIntOrNull()?.let { address = "%02X".format(it) }
                        }
                        "CAN" -> if (stack.contains("Target")) protocol = "CAN"
                        "KWP", "ISO8" -> if (stack.contains("Target") && protocol.isEmpty()) protocol = "KWP2000"
                        "CANId" -> when {
                            stack.contains("SendId") -> sendId = hexId(p.getAttributeValue(null, "Value"))
                            stack.contains("ReceiveId") -> recvId = hexId(p.getAttributeValue(null, "Value"))
                        }
                        "Requests" -> p.getAttributeValue(null, "Endian")?.let { if (it.isNotEmpty()) endian = it }
                        "Request" -> {
                            reqName = p.getAttributeValue(null, "Name") ?: ""
                            reqSent = ""; reqMin = 0; reqManual = false
                            reqReceived = mutableListOf(); reqSendItems = mutableListOf()
                        }
                        "ManuelSend" -> if (reqName != null) reqManual = true
                        "Received" -> if (reqName != null) reqMin = p.getAttributeValue(null, "MinBytes")?.toIntOrNull() ?: 0
                        "DataItem" -> if (reqName != null) {
                            val item = DdtItem(
                                p.getAttributeValue(null, "Name") ?: "",
                                p.getAttributeValue(null, "FirstByte")?.toIntOrNull() ?: 0,
                                p.getAttributeValue(null, "BitOffset")?.toIntOrNull() ?: 0,
                                p.getAttributeValue(null, "Endian") ?: ""
                            )
                            if (stack.contains("Received")) reqReceived += item
                            else if (stack.contains("Sent")) reqSendItems += item
                        }
                        "Data" -> if (reqName == null && p.getAttributeValue(null, "Name") != null) {
                            dName = p.getAttributeValue(null, "Name")
                            dDesc = ""; dBits = 8; dBytes = 1; dScaled = false; dSigned = false; dAscii = false
                            dStep = 1.0; dOffset = 0.0; dDiv = 1.0; dFormat = ""; dUnit = ""; dLists = LinkedHashMap()
                        }
                        "Bytes" -> if (dName != null) {
                            val c = num(p.getAttributeValue(null, "count")) ?: 1.0
                            dBytes = ceil(c).toInt(); dBits = (c * 8).toInt()
                            dAscii = p.getAttributeValue(null, "ascii") == "1"
                        }
                        "Bits" -> if (dName != null) {
                            p.getAttributeValue(null, "count")?.toIntOrNull()?.let { dBits = it; dBytes = ceil(it / 8.0).toInt() }
                            dSigned = !p.getAttributeValue(null, "signed").isNullOrEmpty()
                        }
                        "Scaled" -> if (dName != null) {
                            dScaled = true
                            num(p.getAttributeValue(null, "Step"))?.let { dStep = it }
                            num(p.getAttributeValue(null, "Offset"))?.let { dOffset = it }
                            num(p.getAttributeValue(null, "DivideBy"))?.let { dDiv = it }
                            p.getAttributeValue(null, "Format")?.let { dFormat = it }
                            p.getAttributeValue(null, "Unit")?.let { dUnit = it }
                        }
                        "Item" -> if (dName != null && parent == "List") {
                            val v = p.getAttributeValue(null, "Value")?.trim()?.toIntOrNull()
                            val tx = p.getAttributeValue(null, "Text") ?: ""
                            if (v != null) dLists[v] = tx
                        }
                    }
                    stack += name
                }
                XmlPullParser.TEXT -> text.append(p.text)
                XmlPullParser.END_TAG -> {
                    val name = p.name
                    if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                    when (name) {
                        "SentBytes" -> if (reqName != null) reqSent = text.toString().trim().replace(" ", "")
                        "Description" -> if (dName != null) dDesc = text.toString().trim()
                        "Request" -> {
                            reqName?.let {
                                requests += DdtRequest(it, reqSent, reqMin, reqReceived, reqSendItems, reqManual)
                            }
                            reqName = null
                        }
                        "Data" -> {
                            dName?.let {
                                datas[it] = DdtData(it, dDesc, dBits, dBytes, dScaled, dSigned, dAscii, dStep, dOffset, dDiv, dFormat, dUnit, dLists)
                            }
                            dName = null
                        }
                    }
                    text = StringBuilder()
                }
            }
            event = p.next()
        }
        return DdtEcu(id, ecuName.ifEmpty { id }, protocol, sendId, recvId, endian, address, requests, datas)
    }

    // ---------------- JSON (DDT4All) ----------------

    private fun items(o: JSONObject?): List<DdtItem> {
        if (o == null) return emptyList()
        return o.keys().asSequence().map { k ->
            val v = o.getJSONObject(k)
            DdtItem(k, v.optInt("firstbyte", 0), v.optInt("bitoffset", 0), v.optString("endian", ""))
        }.toList()
    }

    fun parseJson(id: String, text: String): DdtEcu {
        val o = JSONObject(text)
        val obd = o.optJSONObject("obd")
        val requests = mutableListOf<DdtRequest>()
        val arr = o.optJSONArray("requests")
        if (arr != null) for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            requests += DdtRequest(
                name = r.optString("name"),
                sent = r.optString("sentbytes").replace(" ", ""),
                minBytes = r.optInt("minbytes", 0),
                received = items(r.optJSONObject("receivebyte_dataitems")),
                sendItems = items(r.optJSONObject("sendbyte_dataitems")),
                manual = r.optBoolean("manualsend", false)
            )
        }
        val datas = LinkedHashMap<String, DdtData>()
        val d = o.optJSONObject("data")
        if (d != null) for (k in d.keys()) {
            val v = d.getJSONObject(k)
            val lists = LinkedHashMap<Int, String>()
            v.optJSONObject("lists")?.let { l -> for (lk in l.keys()) lk.toIntOrNull()?.let { lists[it] = l.getString(lk) } }
            val bits = v.optInt("bitscount", 8)
            datas[k] = DdtData(
                name = k, description = v.optString("comment", ""), bits = bits,
                bytes = v.optInt("bytescount", ceil(bits / 8.0).toInt()),
                scaled = v.optBoolean("scaled", false), signed = v.optBoolean("signed", false),
                ascii = v.optBoolean("bytesascii", false), step = v.optDouble("step", 1.0),
                offset = v.optDouble("offset", 0.0), divideBy = v.optDouble("divideby", 1.0),
                format = v.optString("format", ""), unit = v.optString("unit", ""), lists = lists
            )
        }
        return DdtEcu(
            id = id,
            ecuName = o.optString("ecuname", id),
            protocol = obd?.optString("protocol", "") ?: "",
            sendId = obd?.optString("send_id", "") ?: "",
            recvId = obd?.optString("recv_id", "") ?: "",
            endian = o.optString("endian", ""),
            address = obd?.optString("funcaddr", "") ?: "",
            requests = requests,
            data = datas
        )
    }
}
