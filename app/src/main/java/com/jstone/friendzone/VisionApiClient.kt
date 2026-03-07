package com.jstone.friendzone

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class VisionApiClient(private val apiKey: String) {

    companion object {
        private const val TAG = "VisionApiClient"
        private const val ENDPOINT = "https://ark.cn-beijing.volces.com/api/v3/chat/completions"
        private const val MODEL = "doubao-seed-2-0-mini-260215"
        private const val PROMPT = """**Friendzone（朋友区/友谊区）**指一种情感关系状态：一方对另一方怀有浪漫或性吸引力，而另一方仅将其视为纯粹的朋友，无意发展进一步的亲密关系 。这个概念在流行文化中广泛使用，常带有无奈、遗憾或调侃的意味。

一、基本定义与核心特征

- 核心本质：双方对关系的期待存在根本性错位，形成一种情感不平衡状态
- 典型表现：有好感的一方常扮演"情感支持者""倾听者"角色，却无法得到浪漫回应
- 常见感受：被"朋友区"的一方可能感到失落、沮丧、焦虑，甚至自我怀疑
- 词性用法：可作名词（"I'm in the friendzone"），也可作动词（"She friendzoned me" - 她把我划入朋友区了）

三、心理学视角

从心理学角度看，朋友区的形成与以下因素相关 ：

1. 关系归类：大脑倾向于根据早期互动快速对他人进行"朋友"或"潜在伴侣"的分类，一旦形成就很难改变
2. 安全型定位：被视为"安全型朋友"（高情绪价值、低威胁、可信赖），反而降低了浪漫吸引力
3. 界限模糊：长期提供情感支持却不表达明确的浪漫意图，会让对方将关系锚定在友情范畴
4. 情感需求差异：一方渴望亲密关系，另一方则满足于现有友谊，不想承担恋爱的风险与责任

现在请根据我之后给你的聊天截图，在图片右方的是我，左边的是对方，请认真确认图片中的文字内容。选择一种情况执行：1.如果你认为这不是聊天记录截图，或者如果感到文字有一点模糊，就输出 NA。2.如果你认为我说话太多了，在写小作文，就输出NC。3.否则，请使用100分制来为每张截图打一个friendzone值。值越高代表越接近friendzone情况,我只要一个数字，不要有多余的输出。"""
    }

    fun analyze(bitmap: Bitmap, callback: (String?) -> Unit) {
        Thread {
            try {
                // Compress to JPEG and Base64-encode
                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
                val base64Image = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

                // Build JSON body safely
                val body = JSONObject().apply {
                    put("model", MODEL)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("type", "image_url")
                                    put("image_url", JSONObject().apply {
                                        put("url", "data:image/png;base64,$base64Image")
                                    })
                                })
                                put(JSONObject().apply {
                                    put("type", "text")
                                    put("text", PROMPT)
                                })
                            })
                        })
                    })
                }.toString()

                val url = URL(ENDPOINT)
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer $apiKey")
                conn.connectTimeout = 30_000
                conn.readTimeout = 100_000
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                val responseCode = conn.responseCode
                val stream = if (responseCode >= 400) conn.errorStream else conn.inputStream
                val response = stream.bufferedReader().readText()
                Log.d(TAG, "Response code: $responseCode, body: $response")

                if (responseCode >= 400) {
                    Log.e(TAG, "Server error $responseCode: $response")
                    callback(null)
                    return@Thread
                }

                val content = JSONObject(response)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()

                callback(content)
            } catch (e: Exception) {
                Log.e(TAG, "API call failed", e)
                callback(null)
            }
        }.start()
    }
}
