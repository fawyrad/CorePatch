package org.lsposed.corepatch

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SearchView
import android.widget.TextView
import android.widget.Toast

/** Edits a local selection; only Save writes the remote module preferences. */
class BlacklistAppsActivity : Activity() {
    private val selectedApps = linkedSetOf<String>()
    private var installedApps = emptyList<BlacklistAppEntry>()
    private var selectionInitialized = false
    private var appsLoaded = false
    private var loadFailed = false
    private var searchQuery = ""
    private val saving: Boolean
        get() = saveState.snapshot() != null
    private var loaderThread: Thread? = null
    private val saveObserver: () -> Unit = { handleSaveResult() }

    private lateinit var summaryView: TextView
    private lateinit var statusView: TextView
    private lateinit var listView: ListView
    private lateinit var searchView: SearchView
    private val appAdapter = AppAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        searchQuery = savedInstanceState?.getString(STATE_SEARCH_QUERY).orEmpty()
        val pendingSave = saveState.snapshot()
        val initialSelection = pendingSave?.selection
            ?: savedInstanceState?.getStringArrayList(STATE_SELECTION)
        initialSelection?.let {
            selectedApps.addAll(it)
            selectionInitialized = true
        }
        createContent()
        updateServiceAvailability()
        loadInstalledApps()
    }

    override fun onResume() {
        super.onResume()
        App.reloadListener = {
            runOnUiThread {
                if (!isDestroyed && !isFinishing) updateServiceAvailability()
            }
        }
        saveResultListener = saveObserver
        handleSaveResult()
        updateServiceAvailability()
    }

    override fun onPause() {
        super.onPause()
        App.reloadListener = {}
        if (saveResultListener === saveObserver) saveResultListener = null
    }

    override fun onDestroy() {
        loaderThread?.interrupt()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SEARCH_QUERY, searchQuery)
        if (selectionInitialized) {
            outState.putStringArrayList(STATE_SELECTION, ArrayList(selectedApps))
        }
        super.onSaveInstanceState(outState)
    }

    private fun updateServiceAvailability() {
        if (!selectionInitialized && App.isServiceAvailable()) {
            val preferences = App.rwPrefs
            val service = App.mService
            try {
                val savedSelection = Config.getBlacklistedApps()
                if (preferences != null && preferences === App.rwPrefs && service === App.mService) {
                    selectedApps.addAll(savedSelection)
                    selectionInitialized = true
                }
            } catch (_: RuntimeException) {
                // A service disconnect must not replace the saved blacklist with an empty one.
            }
        }
        val summary = getString(R.string.blacklist_apps_summary) + "\n\n" +
            getString(R.string.blacklist_apps_shared_user_notice)
        summaryView.text = if (App.isServiceAvailable() && selectionInitialized) {
            summary
        } else {
            summary + "\n\n" + getString(R.string.blacklist_apps_service_unavailable)
        }
        listView.isEnabled = selectionInitialized && !saving
        updateList()
        invalidateOptionsMenu()
    }

    private fun createContent() {
        summaryView = TextView(this).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        statusView = TextView(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        listView = ListView(this).apply {
            adapter = appAdapter
            setOnItemClickListener { _, _, position, _ ->
                if (!selectionInitialized || saving) return@setOnItemClickListener
                val packageName = appAdapter.entries[position].packageName
                if (!selectedApps.remove(packageName)) selectedApps.add(packageName)
                updateList()
            }
        }
        searchView = SearchView(this).apply {
            isIconifiedByDefault = false
            queryHint = getString(R.string.blacklist_apps_search_hint)
            maxWidth = Int.MAX_VALUE
            setPadding(dp(8), 0, dp(8), dp(8))
            setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String?): Boolean {
                    clearFocus()
                    return true
                }

                override fun onQueryTextChange(newText: String?): Boolean {
                    searchQuery = newText.orEmpty()
                    updateList()
                    return true
                }
            })
            setQuery(searchQuery, false)
            clearFocus()
        }
        val content = FrameLayout(this).apply {
            addView(listView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            addView(statusView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            isFocusableInTouchMode = true
            addView(summaryView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(searchView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(content, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            requestFocus()
        })
    }

    @Suppress("DEPRECATION")
    private fun loadInstalledApps() {
        loaderThread = Thread({
            val result = runCatching {
                packageManager.getInstalledApplications(0).map { info ->
                    val label = runCatching { info.loadLabel(packageManager).toString() }
                        .getOrDefault(info.packageName)
                    BlacklistAppEntry(info.packageName, label)
                }.distinctBy { it.packageName }
            }
            if (!Thread.currentThread().isInterrupted) {
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    result.onSuccess {
                        installedApps = it
                        appsLoaded = true
                    }.onFailure {
                        loadFailed = true
                    }
                    updateList()
                    invalidateOptionsMenu()
                }
            }
        }, "CorePatch-app-list").apply { start() }
    }

    private fun updateList() {
        if (!appsLoaded) {
            listView.visibility = View.GONE
            statusView.visibility = View.VISIBLE
            statusView.setText(if (loadFailed) {
                R.string.blacklist_apps_load_failed
            } else {
                R.string.blacklist_apps_loading
            })
            return
        }
        val installedPackages = installedApps.mapTo(hashSetOf()) { it.packageName }
        // Preserve entries even if an app was uninstalled or is temporarily not visible.
        val missingEntries = selectedApps.filterNot { it in installedPackages }
            .map { BlacklistAppEntry(it, it, installed = false) }
        val allEntries = installedApps + missingEntries
        // Filtering changes only visible rows; hidden selections are still saved in full.
        appAdapter.entries = filterBlacklistApps(allEntries, selectedApps, searchQuery)
        appAdapter.notifyDataSetChanged()
        listView.visibility = if (appAdapter.entries.isEmpty()) View.GONE else View.VISIBLE
        statusView.visibility = if (appAdapter.entries.isEmpty()) View.VISIBLE else View.GONE
        statusView.setText(if (allEntries.isEmpty()) {
            R.string.blacklist_apps_empty
        } else {
            R.string.blacklist_apps_no_matches
        })
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, android.R.id.button1, Menu.NONE, R.string.blacklist_apps_save).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }
        menu.add(Menu.NONE, android.R.id.button2, Menu.NONE, android.R.string.cancel).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(android.R.id.button1).isEnabled =
            appsLoaded && selectionInitialized && App.isServiceAvailable() && !saving
        menu.findItem(android.R.id.button2).isEnabled = !saving
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.button1 -> {
                saveBlacklist()
                true
            }
            android.R.id.button2, android.R.id.home -> {
                if (!saving) finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun saveBlacklist() {
        if (saving || !appsLoaded || !selectionInitialized) return
        if (!App.isServiceAvailable()) {
            updateServiceAvailability()
            return
        }
        val selection = selectedApps.toSet()
        if (!startSave(selection)) return
        updateServiceAvailability()
    }

    private fun handleSaveResult() {
        if (isDestroyed || isFinishing) return
        val operation = saveState.snapshot() ?: return
        // A recreated/reopened picker edits the exact snapshot already being committed.
        selectedApps.clear()
        selectedApps.addAll(operation.selection)
        selectionInitialized = true
        val saved = saveState.consume(operation.id)
        if (saved == true) {
            Toast.makeText(this, R.string.blacklist_apps_saved, Toast.LENGTH_LONG).show()
            finish()
        } else {
            if (saved == false) {
                Toast.makeText(this, R.string.blacklist_apps_save_failed, Toast.LENGTH_LONG).show()
            }
            updateServiceAvailability()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private inner class AppAdapter : BaseAdapter() {
        var entries = emptyList<BlacklistAppEntry>()

        override fun getCount(): Int = entries.size
        override fun getItem(position: Int): BlacklistAppEntry = entries[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? LinearLayout ?: LinearLayout(this@BlacklistAppsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(64)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                addView(CheckBox(this@BlacklistAppsActivity).apply {
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                addView(LinearLayout(this@BlacklistAppsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                    addView(TextView(this@BlacklistAppsActivity).apply {
                        setTextAppearance(android.R.style.TextAppearance_Medium)
                    })
                    addView(TextView(this@BlacklistAppsActivity))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            val entry = getItem(position)
            (row.getChildAt(0) as CheckBox).isChecked = entry.packageName in selectedApps
            val labels = row.getChildAt(1) as LinearLayout
            (labels.getChildAt(0) as TextView).text = entry.label
            (labels.getChildAt(1) as TextView).text = if (entry.installed) {
                entry.packageName
            } else {
                getString(R.string.blacklist_apps_not_installed, entry.packageName)
            }
            return row
        }
    }

    companion object {
        private const val STATE_SELECTION = "blacklisted_packages"
        private const val STATE_SEARCH_QUERY = "blacklist_search_query"
        private val saveState = BlacklistSaveState()
        private val saveResultHandler = Handler(Looper.getMainLooper())
        // Only the resumed picker is observed; workers never hold an Activity reference.
        private var saveResultListener: (() -> Unit)? = null

        private fun startSave(selection: Set<String>): Boolean {
            val operation = saveState.begin(selection) ?: return false
            Thread({
                val saved = runCatching { Config.setBlacklistedApps(operation.selection) }
                    .getOrDefault(false)
                saveState.complete(operation.id, saved)
                saveResultHandler.post { saveResultListener?.invoke() }
            }, "CorePatch-blacklist-save").start()
            return true
        }
    }
}
