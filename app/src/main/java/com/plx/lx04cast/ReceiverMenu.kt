package com.plx.lx04cast

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

/** In-place receiver settings. Opening them never destroys the lyrics or stops playback. */
class ReceiverMenu(private val host: PlayerActivity, private val changed: () -> Unit) : FrameLayout(host) {
    private val list = LinearLayout(host)
    private val panel = 0xff282630.toInt()
    private val soft = 0xffc7c4d1.toInt()
    private fun textView(label:String, size:Float, tint:Int=Color.WHITE) = TextView(host).apply {
        text = label
        textSize = size
        setTextColor(tint)
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
    }
    private fun line(h:Int) = LinearLayout(host).also { row ->
        row.gravity = Gravity.CENTER_VERTICAL
        list.addView(row, LinearLayout.LayoutParams(-1,h))
    }
    private fun divider() {
        list.addView(View(host).apply { setBackgroundColor(0x25ffffff) }, LinearLayout.LayoutParams(-1,1))
    }
    private fun toggle(label:String, checked:Boolean, update:(Boolean)->Unit) {
        divider()
        val row = line(91)
        row.addView(textView(label,28f),LinearLayout.LayoutParams(0,-1,1f))
        val button = Switch(host).apply {
            isChecked = checked
            contentDescription = label
            setOnCheckedChangeListener { _, value -> update(value); changed() }
            scaleX = 1.38f; scaleY = 1.38f
        }
        row.addView(button,LinearLayout.LayoutParams(-2,-1).apply { rightMargin = 12 })
        row.setOnClickListener { button.toggle() }
    }
    init {
        elevation = 30f * resources.displayMetrics.density
        isClickable = true
        setBackgroundColor(0x82000000.toInt())
        setOnClickListener { visibility = GONE }
        list.apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(panel); cornerRadius = 35f }
            setPadding(40,18,40,22)
            isClickable = true
        }
        addView(list, LayoutParams(680,-2,Gravity.CENTER))
        val heading = line(82)
        heading.addView(textView("接收设置",34f).apply { typeface=Typeface.DEFAULT_BOLD },
            LinearLayout.LayoutParams(0,-1,1f))
        heading.addView(textView("完成",27f,0xffffb2a9.toInt()).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setOnClickListener { this@ReceiverMenu.visibility = GONE }
        },LinearLayout.LayoutParams(100,-1))
        divider()
        val nameRow = line(95)
        nameRow.addView(textView("设备名称",28f))
        val name = textView(AppSettings.deviceName,25f,soft).apply {
            isSingleLine=true
            ellipsize=TextUtils.TruncateAt.END
            gravity=Gravity.CENTER_VERTICAL or Gravity.END
        }
        nameRow.addView(name, LinearLayout.LayoutParams(0,-1,1f).apply { leftMargin = 30 })
        nameRow.addView(textView("  ›",35f,soft))
        nameRow.setOnClickListener {
            val input = EditText(host).apply {
                setSingleLine()
                inputType=InputType.TYPE_CLASS_TEXT
                setText(AppSettings.deviceName)
                setSelection(text.length)
                hint=AppSettings.DEFAULT_NAME
            }
            val dialog=AlertDialog.Builder(host)
                .setTitle("设备名称")
                .setView(FrameLayout(host).apply { setPadding(32,8,32,0); addView(input) })
                .setPositiveButton("保存") { _,_ ->
                    AppSettings.deviceName=input.text.toString()
                    name.text=AppSettings.deviceName
                    CastService.applySettings(host)
                    changed()
                }
                .setNegativeButton("取消",null).create()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dialog.show()
            input.requestFocus()
        }
        toggle("AirPlay 音频", AppSettings.airPlayEnabled) {
            AppSettings.airPlayEnabled=it
            CastService.applySettings(host)
        }
        toggle("DLNA 音频", AppSettings.dlnaEnabled) {
            AppSettings.dlnaEnabled=it
            CastService.applySettings(host)
        }
        toggle("小爱语音控制", AppSettings.voiceEnabled) {
            AppSettings.voiceEnabled = it
            if (AppSettings.airPlayEnabled || AppSettings.dlnaEnabled) CastService.applySettings(host)
            if (it && host.checkSelfPermission("android.permission.READ_LOGS") !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(host, "语音转发还需通过 ADB 授予读取日志权限，详见项目说明", Toast.LENGTH_LONG).show()
            }
        }
        if (android.os.Build.MODEL == "X08A") {
            toggle("原厂首页音乐卡片（实验）", AppSettings.stockCard) {
                AppSettings.stockCard = it
                if (AppSettings.airPlayEnabled) CastService.applySettings(host)
            }
        }
        toggle("开机自启", AppSettings.bootAutostart) { AppSettings.bootAutostart=it }
    }
}
