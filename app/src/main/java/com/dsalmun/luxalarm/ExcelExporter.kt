/*
 * This file is part of Lux Alarm, authored by Daniel Salmun.
 *
 * Lux Alarm is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Lux Alarm is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Lux Alarm.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.dsalmun.luxalarm

import android.content.Context
import com.dsalmun.luxalarm.data.AlarmStatEvent
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a valid OOXML (.xlsx) workbook with a wake-up statistics sheet and an embedded
 * column chart (Reaction Time & Lux) using only standard JDK ZipOutputStream.
 */
object ExcelExporter {

    fun exportStatsToXlsx(context: Context, events: List<AlarmStatEvent>): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(exportDir, "lux_alarm_stats_$timestamp.xlsx")
        writeWorkbook(outFile, events)
        return outFile
    }

    internal fun writeWorkbook(outFile: File, events: List<AlarmStatEvent>) {
        val ordered = events.sortedBy { it.startedAtMillis }
        val dataRowCount = ordered.size.coerceAtLeast(1)
        val lastDataRow = 1 + dataRowCount

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            zip.writeEntry("[Content_Types].xml", contentTypesXml())
            zip.writeEntry("_rels/.rels", rootRelsXml())
            zip.writeEntry("xl/workbook.xml", workbookXml())
            zip.writeEntry("xl/_rels/workbook.xml.rels", workbookRelsXml())
            zip.writeEntry("xl/styles.xml", stylesXml())
            zip.writeEntry("xl/worksheets/sheet1.xml", sheet1Xml(ordered))
            zip.writeEntry("xl/worksheets/_rels/sheet1.xml.rels", sheet1RelsXml())
            zip.writeEntry("xl/drawings/drawing1.xml", drawingXml())
            zip.writeEntry("xl/drawings/_rels/drawing1.xml.rels", drawingRelsXml())
            zip.writeEntry("xl/charts/chart1.xml", chartXml(lastDataRow))
        }
    }

    private fun ZipOutputStream.writeEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun escapeXml(text: String): String =
        text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun contentTypesXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  <Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>
  <Override PartName="/xl/charts/chart1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawingml.chart+xml"/>
</Types>"""

    private fun rootRelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private fun workbookXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Wakeup Stats" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

    private fun workbookRelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private fun stylesXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><name val="Calibri"/></font>
  </fonts>
  <fills count="2">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE0E7FF"/></patternFill></fill>
  </fills>
  <borders count="1"><border/></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="1" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""

    private fun sheet1Xml(events: List<AlarmStatEvent>): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val rows = StringBuilder()

        // Row 1: Headers
        val headers =
            listOf(
                "Date & Time",
                "Alarm Label",
                "Type",
                "Dismissal Method",
                "Reaction (s)",
                "Lux at Silence",
                "Re-triggers",
                "Monitor (min)",
            )
        rows.append("<row r=\"1\">")
        headers.forEachIndexed { idx, title ->
            val col = ('A' + idx)
            rows.append("<c r=\"$col" + "1\" t=\"inlineStr\" s=\"1\"><is><t>${escapeXml(title)}</t></is></c>")
        }
        rows.append("</row>")

        if (events.isEmpty()) {
            rows.append("<row r=\"2\">")
            rows.append("<c r=\"A2\" t=\"inlineStr\"><is><t>No data</t></is></c>")
            rows.append("<c r=\"E2\"><v>0</v></c>")
            rows.append("<c r=\"F2\"><v>0</v></c>")
            rows.append("</row>")
        } else {
            events.forEachIndexed { index, event ->
                val r = index + 2
                val dateText = dateFmt.format(Date(event.startedAtMillis))
                val label = event.alarmLabel.ifBlank { "Alarm #${event.alarmId}" }
                val type = if (event.isRepeating) "Repeating" else "One-shot"
                rows.append("<row r=\"$r\">")
                rows.append("<c r=\"A$r\" t=\"inlineStr\"><is><t>${escapeXml(dateText)}</t></is></c>")
                rows.append("<c r=\"B$r\" t=\"inlineStr\"><is><t>${escapeXml(label)}</t></is></c>")
                rows.append("<c r=\"C$r\" t=\"inlineStr\"><is><t>$type</t></is></c>")
                rows.append("<c r=\"D$r\" t=\"inlineStr\"><is><t>${escapeXml(event.dismissalMethod)}</t></is></c>")
                rows.append("<c r=\"E$r\"><v>${event.reactionSeconds}</v></c>")
                rows.append("<c r=\"F$r\"><v>${event.luxAtSilence.toInt()}</v></c>")
                rows.append("<c r=\"G$r\"><v>${event.retriggerCount}</v></c>")
                rows.append("<c r=\"H$r\"><v>${event.monitorDurationMinutes}</v></c>")
                rows.append("</row>")
            }
        }

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <cols>
    <col min="1" max="1" width="18" customWidth="1"/>
    <col min="2" max="2" width="24" customWidth="1"/>
    <col min="3" max="4" width="16" customWidth="1"/>
    <col min="5" max="8" width="14" customWidth="1"/>
  </cols>
  <sheetData>$rows</sheetData>
  <drawing r:id="rId1"/>
</worksheet>"""
    }

    private fun sheet1RelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/>
</Relationships>"""

    private fun drawingXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  <xdr:twoCellAnchor>
    <xdr:from><xdr:col>9</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>1</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>
    <xdr:to><xdr:col>18</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>20</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>
    <xdr:graphicFrame macro="">
      <xdr:nvGraphicFramePr>
        <xdr:cNvPr id="2" name="Wakeup Timeline Chart"/>
        <xdr:cNvGraphicFramePr/>
      </xdr:nvGraphicFramePr>
      <xdr:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/></xdr:xfrm>
      <a:graphic>
        <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
          <c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:id="rId1"/>
        </a:graphicData>
      </a:graphic>
    </xdr:graphicFrame>
    <xdr:clientData/>
  </xdr:twoCellAnchor>
</xdr:wsDr>"""

    private fun drawingRelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart1.xml"/>
</Relationships>"""

    private fun chartXml(lastDataRow: Int): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  <c:chart>
    <c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>Lux Alarm Wake-up Timeline</a:t></a:r></a:p></c:rich></c:tx></c:title>
    <c:plotArea>
      <c:layout/>
      <c:barChart>
        <c:barDir val="col"/>
        <c:grouping val="clustered"/>
        <c:ser>
          <c:idx val="0"/><c:order val="0"/>
          <c:tx><c:strRef><c:f>'Wakeup Stats'!${'$'}E${'$'}1</c:f></c:strRef></c:tx>
          <c:cat><c:strRef><c:f>'Wakeup Stats'!${'$'}A${'$'}2:${'$'}A${'$'}$lastDataRow</c:f></c:strRef></c:cat>
          <c:val><c:numRef><c:f>'Wakeup Stats'!${'$'}E${'$'}2:${'$'}E${'$'}$lastDataRow</c:f></c:numRef></c:val>
        </c:ser>
        <c:ser>
          <c:idx val="1"/><c:order val="1"/>
          <c:tx><c:strRef><c:f>'Wakeup Stats'!${'$'}F${'$'}1</c:f></c:strRef></c:tx>
          <c:cat><c:strRef><c:f>'Wakeup Stats'!${'$'}A${'$'}2:${'$'}A${'$'}$lastDataRow</c:f></c:strRef></c:cat>
          <c:val><c:numRef><c:f>'Wakeup Stats'!${'$'}F${'$'}2:${'$'}F${'$'}$lastDataRow</c:f></c:numRef></c:val>
        </c:ser>
        <c:axId val="1"/><c:axId val="2"/>
      </c:barChart>
      <c:catAx><c:axId val="1"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="b"/><c:crossAx val="2"/></c:catAx>
      <c:valAx><c:axId val="2"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="l"/><c:crossAx val="1"/></c:valAx>
    </c:plotArea>
    <c:legend><c:legendPos val="b"/></c:legend>
  </c:chart>
</c:chartSpace>"""
}
