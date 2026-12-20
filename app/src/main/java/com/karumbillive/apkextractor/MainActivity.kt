package com.karumbillive.apkextractor

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class AppItem(
    val name: String,
    val packageName: String,
    val appInfo: ApplicationInfo,
    val isSystem: Boolean
)

class MainActivity : AppCompatActivity() {

    private lateinit var adapter: AppAdapter
    private var allApps: List<AppItem> = emptyList()
    private var currentQuery: String = ""
    private var includeSystemApps: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val btnAbout = findViewById<Button>(R.id.btnAbout)
        btnAbout.setOnClickListener { showAboutDialog() }

        val etSearch = findViewById<EditText>(R.id.etSearch)
        val switchSystemApps = findViewById<SwitchCompat>(R.id.switchSystemApps)
        val rvApps = findViewById<RecyclerView>(R.id.rvApps)
        rvApps.layoutManager = LinearLayoutManager(this)

        allApps = loadInstalledApps()
        adapter = AppAdapter(
            items = emptyList(),
            onExtractClick = { item -> extractApp(item) },
            onShareClick = { item -> shareApp(item) }
        )
        rvApps.adapter = adapter
        applyFilters()

        switchSystemApps.setOnCheckedChangeListener { _, isChecked ->
            includeSystemApps = isChecked
            applyFilters()
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim()?.lowercase().orEmpty()
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.about_title)
            .setMessage(R.string.about_message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun applyFilters() {
        val filtered = allApps.filter { item ->
            val matchesSystem = includeSystemApps || !item.isSystem
            val matchesSearch = currentQuery.isEmpty() ||
                item.name.lowercase().contains(currentQuery) ||
                item.packageName.lowercase().contains(currentQuery)
            matchesSystem && matchesSearch
        }
        adapter.updateList(filtered)
    }

    private fun loadInstalledApps(): List<AppItem> {
        val pm = packageManager
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

        return packages
            .map {
                AppItem(
                    name = pm.getApplicationLabel(it).toString(),
                    packageName = it.packageName,
                    appInfo = it,
                    isSystem = (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    private fun buildExportFile(item: AppItem, outDir: File): Pair<File, Boolean> {
        if (!outDir.exists()) outDir.mkdirs()

        val safeName = "${item.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")}_${item.packageName}"
        val splitPaths = item.appInfo.splitSourceDirs

        return if (splitPaths != null && splitPaths.isNotEmpty()) {
            val allApkFiles = mutableListOf(File(item.appInfo.sourceDir))
            allApkFiles.addAll(splitPaths.map { File(it) })

            val zipFile = File(outDir, "$safeName.apks.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                for (apk in allApkFiles) {
                    if (!apk.exists()) continue
                    FileInputStream(apk).use { fis ->
                        zos.putNextEntry(ZipEntry(apk.name))
                        fis.copyTo(zos)
                        zos.closeEntry()
                    }
                }
            }
            zipFile to true
        } else {
            val sourceApk = File(item.appInfo.sourceDir)
            val targetApk = File(outDir, "$safeName.apk")
            FileInputStream(sourceApk).use { input ->
                FileOutputStream(targetApk).use { output ->
                    input.copyTo(output)
                }
            }
            targetApk to false
        }
    }

    private fun extractApp(item: AppItem) {
        try {
            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "ExtractedAPKs"
            )
            val (savedFile, isSplit) = buildExportFile(item, outDir)
            val label = if (isSplit) "Split APK" else "APK"
            Toast.makeText(this, "$label സേവ് ചെയ്തു: ${savedFile.name}", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "പിശക്: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareApp(item: AppItem) {
        try {
            val shareDir = File(cacheDir, "shared_apks")
            val (shareFile, isSplit) = buildExportFile(item, shareDir)
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                shareFile
            )
            val mimeType = if (isSplit) {
                "application/zip"
            } else {
                "application/vnd.android.package-archive"
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, item.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share ${item.name}"))
        } catch (e: Exception) {
            Toast.makeText(this, "Share പിശക്: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

class AppAdapter(
    private var items: List<AppItem>,
    private val onExtractClick: (AppItem) -> Unit,
    private val onShareClick: (AppItem) -> Unit
) : RecyclerView.Adapter<AppAdapter.ViewHolder>() {

    class ViewHolder(
        root: View,
        val ivIcon: ImageView,
        val tvName: TextView,
        val tvPkg: TextView,
        val btnExtract: Button,
        val btnShare: Button
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val context = parent.context
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(12, 18, 12, 18)
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val icon = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(108, 108)
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 0, 12, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val name = TextView(context).apply {
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
        }

        val pkg = TextView(context).apply {
            textSize = 11f
        }

        textCol.addView(name)
        textCol.addView(pkg)

        val btnCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        val btnExtract = Button(context).apply {
            text = "Extract"
            textSize = 11f
        }

        val btnShare = Button(context).apply {
            text = "Share"
            textSize = 11f
        }

        btnCol.addView(btnExtract)
        btnCol.addView(btnShare)

        container.addView(icon)
        container.addView(textCol)
        container.addView(btnCol)

        return ViewHolder(container, icon, name, pkg, btnExtract, btnShare)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val pm = holder.itemView.context.packageManager
        holder.ivIcon.setImageDrawable(pm.getApplicationIcon(item.appInfo))
        holder.tvName.text = if (item.isSystem) "${item.name} [System]" else item.name
        holder.tvPkg.text = item.packageName
        holder.btnExtract.setOnClickListener { onExtractClick(item) }
        holder.btnShare.setOnClickListener { onShareClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun updateList(newItems: List<AppItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
