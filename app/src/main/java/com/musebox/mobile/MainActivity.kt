package com.musebox.mobile

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.webkit.WebViewFeature
import com.musebox.mobile.databinding.ActivityMainBinding
import com.musebox.mobile.databinding.DialogBulkBinding
import com.musebox.mobile.databinding.DialogProfileBinding
import com.musebox.mobile.databinding.DialogSettingsBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: ProfileRepository
    private lateinit var adapter: ProfileAdapter

    private var allProfiles: List<MuseProfile> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = ProfileRepository(this)
        adapter = ProfileAdapter(
            onOpen = { openProfileBrowser(it) },
            onEdit = { showProfileDialog(it) },
            onDelete = { confirmDeleteProfile(it) }
        )

        binding.rvProfiles.layoutManager = LinearLayoutManager(this)
        binding.rvProfiles.adapter = adapter

        binding.btnAddProfile.setOnClickListener { showProfileDialog(null) }
        binding.btnBulkCreate.setOnClickListener { showBulkDialog() }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        checkMultiProfileSupport()
        reloadProfiles()
    }

    override fun onResume() {
        super.onResume()
        reloadProfiles()
    }

    private fun checkMultiProfileSupport() {
        val supported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        if (!supported) {
            binding.tvWarningBanner.visibility = View.VISIBLE
            binding.tvWarningBanner.text =
                "Perbarui 'Android System WebView' di Play Store agar sesi login tiap profil benar-benar terpisah."
        } else {
            binding.tvWarningBanner.visibility = View.GONE
        }
    }

    private fun reloadProfiles() {
        allProfiles = repo.getProfiles()
        binding.tvProfileCount.text = "Total Profil: ${allProfiles.size}"
        applyFilter()
    }

    private fun applyFilter() {
        val query = binding.etSearch.text?.toString()?.trim()?.lowercase().orEmpty()
        val filtered = if (query.isEmpty()) {
            allProfiles
        } else {
            allProfiles.filter {
                it.name.lowercase().contains(query) ||
                    it.museAccount.lowercase().contains(query)
            }
        }

        adapter.submitList(filtered)
        binding.tvEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.tvEmptyState.text = if (allProfiles.isEmpty()) {
            "Belum ada profil Muse.\nTekan '+ Tambah' atau 'Buat Banyak' untuk mulai."
        } else {
            "Tidak ada profil yang cocok dengan pencarian."
        }
    }

    private fun openProfileBrowser(profile: MuseProfile) {
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_PROFILE_NAME, profile.name)
            putExtra(BrowserActivity.EXTRA_PROFILE_KEY, profile.profileKey)
        }
        startActivity(intent)
    }

    private fun showProfileDialog(existing: MuseProfile?) {
        val dialogBinding = DialogProfileBinding.inflate(layoutInflater)
        val defaultName = existing?.name
            ?: "Muse ${(allProfiles.size + 1).toString().padStart(2, '0')}"

        dialogBinding.etProfileName.setText(defaultName)
        dialogBinding.etMuseAccount.setText(existing?.museAccount.orEmpty())

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Tambah Profil" else "Edit Profil")
            .setView(dialogBinding.root)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Simpan") { _, _ ->
                saveProfileFromDialog(existing, dialogBinding, openImmediately = false)
            }
            .setPositiveButton("Simpan & Buka") { _, _ ->
                saveProfileFromDialog(existing, dialogBinding, openImmediately = true)
            }
            .show()
    }

    private fun saveProfileFromDialog(
        existing: MuseProfile?,
        dialogBinding: DialogProfileBinding,
        openImmediately: Boolean
    ) {
        val name = dialogBinding.etProfileName.text?.toString()?.trim().orEmpty()
        val account = dialogBinding.etMuseAccount.text?.toString()?.trim().orEmpty()
        if (name.isEmpty()) {
            Toast.makeText(this, "Nama profil wajib diisi", Toast.LENGTH_SHORT).show()
            return
        }

        val targetProfile = if (existing == null) {
            repo.addProfile(name, account)
        } else {
            repo.updateProfile(existing.id, name, account)
            existing.copy(name = name, museAccount = account)
        }

        reloadProfiles()
        if (openImmediately) {
            openProfileBrowser(targetProfile)
        } else {
            Toast.makeText(this, "Profil disimpan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBulkDialog() {
        val dialogBinding = DialogBulkBinding.inflate(layoutInflater)
        dialogBinding.etBulkPrefix.setText("Muse")
        dialogBinding.etBulkStart.setText((allProfiles.size + 1).toString())
        dialogBinding.etBulkCount.setText("10")

        AlertDialog.Builder(this)
            .setTitle("Buat Banyak Profil")
            .setView(dialogBinding.root)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Buat Sekarang") { _, _ ->
                val prefix = dialogBinding.etBulkPrefix.text?.toString()?.trim().orEmpty().ifEmpty { "Muse" }
                val start = dialogBinding.etBulkStart.text?.toString()?.toIntOrNull() ?: 1
                val count = dialogBinding.etBulkCount.text?.toString()?.toIntOrNull() ?: 10
                val created = repo.addBulkProfiles(prefix, start, count)
                reloadProfiles()
                Toast.makeText(this, "$created profil berhasil dibuat", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showSettingsDialog() {
        val settings = repo.getSettings()
        val dialogBinding = DialogSettingsBinding.inflate(layoutInflater)
        dialogBinding.etMuseUrl.setText(settings.museUrl)
        dialogBinding.swDomainGuard.isChecked = settings.domainGuardEnabled

        AlertDialog.Builder(this)
            .setTitle("Pengaturan MuseBox")
            .setView(dialogBinding.root)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                val url = dialogBinding.etMuseUrl.text?.toString().orEmpty()
                val guard = dialogBinding.swDomainGuard.isChecked
                repo.saveSettings(url, guard)
                Toast.makeText(this, "Pengaturan disimpan", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun confirmDeleteProfile(profile: MuseProfile) {
        AlertDialog.Builder(this)
            .setTitle("Hapus Profil?")
            .setMessage("Hapus \"${profile.name}\" beserta seluruh sesi login & cookie-nya di HP ini?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                repo.deleteProfile(profile)
                reloadProfiles()
                Toast.makeText(this, "${profile.name} dihapus", Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}
