package com.nicitaacom.supamera

import android.view.WindowManager
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.*

fun MainActivity.lookMenu() {
    val d = sheet(prefs.look.name, .50f, 0f)
    val p = prefs
    fun update(l: Look) {
        p.look = l
        updateGrade()
    }
    d.pick("Film stock", p.look.name, p.looks.map { it.name }) { name ->
        setLook(p.looks.first { it.name == name })
        d.dismiss()
        lookMenu()
    }
    d.slider("Intensity", p.look.intensity, 0, 100, { "$it%" }) {
        update(p.look.copy(intensity = it))
    }
    d.button("Save as profile", true) {
        saveProfile(p.look.copy(iso = controls.iso, ev = controls.ev)) { d.dismiss() }
    }
    d.section("Light & color")
    d.slider("Temperature", p.look.warmth, -100, 100) { update(p.look.copy(warmth = it)) }
    d.slider("Tint", p.look.tint, -100, 100) { update(p.look.copy(tint = it)) }
    d.slider("Contrast", p.look.contrast, -100, 100) { update(p.look.copy(contrast = it)) }
    d.slider("Saturation", p.look.saturation, -100, 100) { update(p.look.copy(saturation = it)) }
    d.slider("Lift shadows", p.look.shadows, 0, 100) { update(p.look.copy(shadows = it)) }
    d.slider("Protect highlights", p.look.highlights, 0, 100) {
        update(p.look.copy(highlights = it))
    }
    d.slider("Teal & gold", p.look.teal, 0, 100) { update(p.look.copy(teal = it)) }
    d.slider("Fade", p.look.fade, 0, 100) { update(p.look.copy(fade = it)) }
    d.section("Texture")
    d.slider("Soft background", p.look.blur, 0, 100) { update(p.look.copy(blur = it)) }
    d.note("Keeps the center sharp and softens the edges. This simulates a shallow focus effect.")
    d.slider("Grain", p.look.grain, 0, 100) { update(p.look.copy(grain = it)) }
    d.slider("Grain size", p.look.size, 0, 100) { update(p.look.copy(size = it)) }
    d.slider("Vignette", p.look.vignette, 0, 100) { update(p.look.copy(vignette = it)) }
    d.slider("Bloom", p.look.bloom, 0, 100) { update(p.look.copy(bloom = it)) }
    d.slider("Red halation", p.look.halo, 0, 100) { update(p.look.copy(halo = it)) }
    d.slider("Light leaks", p.look.leak, 0, 100) { update(p.look.copy(leak = it)) }
    d.slider("Vertical scratches", p.look.scratches, 0, 100) { update(p.look.copy(scratches = it)) }
    d.slider("VHS", p.look.vhs, 0, 100) { update(p.look.copy(vhs = it)) }
    val gates = listOf("Off", "16 mm", "Super 8")
    d.pick("Film gate", gates[p.look.gate], gates) { update(p.look.copy(gate = gates.indexOf(it))) }
    d.button("Import .cube LUT") {
        d.dismiss()
        pickFile(arrayOf("*/*")) { uri ->
            io.execute {
                val result = runCatching { Library(this).importCube(uri) }
                main.post {
                    result
                        .onSuccess {
                            update(p.look.copy(lut = it))
                            lookMenu()
                        }
                        .onFailure {
                            toast("Choose a standard 3D .cube LUT, up to 65 points per side.")
                        }
                }
            }
        }
    }
    if (p.look.lut.isNotEmpty())
        d.button("Remove LUT") {
            update(p.look.copy(lut = ""))
            d.dismiss()
            lookMenu()
        }
    d.button("Reset look") {
        setLook(p.looks.find { it.name == p.look.name } ?: STOCK.first())
        d.dismiss()
    }
    if (p.stocks.none { it.name == p.look.name })
        d.button("Delete profile") {
            val ask = sheet("Delete ${p.look.name}?")
            ask.note("Existing photos and videos will stay in their folders.")
            ask.button("Delete") {
                p.forget(p.look.name)
                setLook(p.look)
                ask.dismiss()
                d.dismiss()
            }
            ask.open()
        }
    d.open()
}

private fun MainActivity.saveProfile(look: Look, onSaved: () -> Unit) {
    val d = sheet("Save profile")
    val stocks = prefs.stocks
    val name = d.input(if (stocks.any { it.name == look.name }) "" else look.name, "Profile name")
    d.note(
        "Saves the film settings, ISO and exposure compensation. This name can also be used for folders and filenames."
    )
    d.button("Save & apply", true) {
        val s = name.text.toString().trim()
        if (
            s.isEmpty() ||
                s != safePart(s) ||
                s.length > 32 ||
                stocks.any { it.name.equals(s, true) }
        ) {
            name.error = "Use a unique name up to 32 characters without slashes"
        } else {
            fun save() {
                val l = look.copy(name = s)
                prefs.save(l)
                setLook(l)
                d.dismiss()
                onSaved()
            }
            if (prefs.looks.any { it.name == s }) {
                val ask = sheet("Replace $s?")
                ask.button("Replace saved profile") {
                    ask.dismiss()
                    save()
                }
                ask.open()
            } else save()
        }
    }
    d.open()
}

fun MainActivity.director() {
    val d = sheet("AI camera")
    d.toggle("Pick the look for me", prefs.aiScene) { prefs.aiScene = it }
    d.note(
        "Each time you tap SHOOT or REC, AI recognizes the scene and adds the look that suits it: Food, Skin, Sunset, City, Life or Night. Works with Natural selected. Any other film stays your choice."
    )
    d.toggle("Enhance photos and videos", prefs.aiColor) { prefs.aiColor = it }
    d.note(
        "AI corrects light, contrast and color for every capture, and cleans noise from photos. Faces and text are never redrawn."
    )
    d.note("Both run on this phone and work offline. Your photos and videos are not uploaded.")
    d.section("Describe a scene")
    d.note("Describe the subject, lighting and mood. Try “Food on a dark table by a sunny window”.")
    val prompt = d.input("", "What are you filming?")
    d.button("Suggest offline", true) {
        if (prompt.text.isBlank()) prompt.error = "Describe your scene"
        else previewProfile(suggest(prompt.text.toString())) { d.dismiss() }
    }
    d.note("Offline suggestions match keywords and keep ISO automatic.")
    d.section("Optional · OpenAI")
    d.note(
        "Only your typed description is sent to OpenAI. Camera images, recordings and location stay on this phone. Uses your own API billing. The key is used for one request and is never saved by Supamera."
    )
    d.button("Use OpenAI") {
        if (prompt.text.isBlank()) {
            prompt.error = "Describe your scene"
            return@button
        }
        val keyBox = sheet("One-time API key")
        keyBox.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val field = keyBox.input("", "sk-…", true)
        val note = keyBox.note("Use your personal OpenAI API key. Account sign-in is not required.")
        var busy = false
        keyBox.setOnDismissListener { field.text.clear() }
        keyBox.button("Send description", true) {
            if (!busy) {
                val key = field.text.toString().trim()
                if (!key.startsWith("sk-") || key.any { it.isWhitespace() })
                    field.error = "Enter an OpenAI API key"
                else {
                    val text = prompt.text.toString().take(1400)
                    busy = true
                    field.text.clear()
                    note.text = "Choosing camera settings…"
                    io.execute {
                        val result = runCatching { RemoteProfile.create(text, key) }
                        main.post {
                            busy = false
                            if (keyBox.isShowing && !isDestroyed) {
                                result
                                    .onSuccess { l ->
                                        keyBox.dismiss()
                                        val valid =
                                            if (l.iso > 0 && lens.manual)
                                                lens.sensitivity?.clamp(l.iso) ?: 0
                                            else 0
                                        previewProfile(l.copy(iso = valid)) { d.dismiss() }
                                    }
                                    .onFailure {
                                        note.text =
                                            if (it is ApiFailure) it.message
                                            else
                                                "Unable to get a suggested profile. Try offline suggestions."
                                    }
                            }
                        }
                    }
                }
            }
        }
        keyBox.open()
    }
    d.open()
}

private fun MainActivity.previewProfile(suggestion: Look, close: () -> Unit) {
    val i = STOCK.indexOfFirst { it.name == suggestion.name }
    val l = if (i < 0) suggestion else suggestion.copy(name = prefs.stocks[i].name)
    val result = sheet("Suggested profile")
    val iso = if (l.iso == 0) "Auto" else l.iso.toString()
    result.note(
        "${l.name}  ·  ISO $iso  ·  ${l.ev/10f} EV\nTemperature ${l.warmth}  ·  Contrast ${l.contrast}\nSaturation ${l.saturation}  ·  Grain ${l.grain}\nShadows ${l.shadows}  ·  Highlights ${l.highlights}"
    )
    if (l.iso > 0) result.note("Manual ISO locks exposure. Use Auto in changing light.")
    result.button("Save as profile", true) {
        saveProfile(l) {
            result.dismiss()
            close()
        }
    }
    result.button("Use without saving") {
        setLook(l)
        result.dismiss()
        close()
    }
    result.open()
}

private class ApiFailure(s: String) : Exception(s)

private object RemoteProfile {
    fun create(text: String, key: String): Look {
        val fields =
            listOf(
                "stock",
                "iso",
                "evTenths",
                "warmth",
                "saturation",
                "contrast",
                "grain",
                "shadows",
                "highlights",
                "bloom",
            )
        val definitions = JSONObject()
        fields.forEach { name ->
            definitions.put(
                name,
                if (name == "stock")
                    JSONObject().put("type", "string").put("enum", JSONArray(STOCK.map { it.name }))
                else JSONObject().put("type", "integer"),
            )
        }
        val schema =
            JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put("properties", definitions)
                .put("required", JSONArray(fields))
        val format =
            JSONObject()
                .put("type", "json_schema")
                .put("name", "film")
                .put("strict", true)
                .put("schema", schema)
        val body =
            JSONObject()
                .put("model", "gpt-5.4-nano")
                .put("store", false)
                .put(
                    "instructions",
                    "Choose a mobile camera film look for the described scene. ISO 0 for automatic unless manual was requested, otherwise 50 to 6400. EV in tenths -15 to 15. Warmth, contrast and saturation -100 to 100. Other controls 0 to 100. Prefer subtle, natural skin and highlight protection.",
                )
                .put("input", text)
                .put("text", JSONObject().put("format", format))
                .put("max_output_tokens", 1200)
        val c = URL("https://api.openai.com/v1/responses").openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 10000
            c.readTimeout = 35000
            c.doOutput = true
            c.requestMethod = "POST"
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299)
                throw ApiFailure(
                    when (c.responseCode) {
                        401,
                        403 -> "Key or project access rejected."
                        429 -> "API usage limit reached. Check your API billing or retry later."
                        else ->
                            "OpenAI request failed (HTTP ${c.responseCode}). Try offline suggestions."
                    }
                )
            val output =
                JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    .getJSONArray("output")
            for (i in 0 until output.length()) {
                val part = output.getJSONObject(i).optJSONArray("content") ?: continue
                for (j in 0 until part.length()) {
                    val message = part.getJSONObject(j)
                    if (message.optString("type") != "output_text") continue
                    val o = JSONObject(message.getString("text"))
                    fun n(k: String, lo: Int = 0, hi: Int = 100) = o.getInt(k).coerceIn(lo, hi)
                    return STOCK.first { it.name == o.getString("stock") }
                        .copy(
                            iso = n("iso", 0, 6400),
                            ev = n("evTenths", -15, 15),
                            warmth = n("warmth", -100),
                            saturation = n("saturation", -100),
                            contrast = n("contrast", -100),
                            grain = n("grain"),
                            shadows = n("shadows"),
                            highlights = n("highlights"),
                            bloom = n("bloom"),
                        )
                }
            }
            throw ApiFailure("No complete profile was returned.")
        } finally {
            c.disconnect()
        }
    }
}
