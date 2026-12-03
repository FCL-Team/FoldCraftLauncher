package com.tungsten.fcl.ui.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.mio.skin.SkinRenderer
import com.mio.skin.restoreSkinSwitches
import com.mio.ui.applySelectableItemStyle
import com.mio.util.getScreenHeight
import com.mio.util.getScreenWidth
import com.tungsten.fcl.R
import com.tungsten.fcl.activity.MainActivity
import com.tungsten.fcl.databinding.DialogMicrosoftAccountSkinBinding
import com.tungsten.fcl.databinding.ItemAccountCapeBinding
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.auth.AuthenticationException
import com.tungsten.fclcore.auth.microsoft.MicrosoftAccount
import com.tungsten.fclcore.auth.microsoft.MicrosoftService.MinecraftProfileResponseCape
import com.tungsten.fclcore.util.Logging.LOG
import com.tungsten.fclcore.util.skin.InvalidSkinException
import com.tungsten.fclcore.util.skin.NormalizedSkin
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.component.dialog.FCLDialog
import com.tungsten.fcllibrary.component.theme.ThemeEngine
import com.tungsten.fcllibrary.component.view.FCLImageView
import com.tungsten.fcllibrary.component.view.FCLTextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level
import kotlin.math.roundToInt

class MicrosoftAccountSkinDialog(
    context: Context,
    private val accountListItem: AccountListItem
) : FCLDialog(context), View.OnClickListener {

    private val account: MicrosoftAccount = accountListItem.account as MicrosoftAccount
    private var binding: DialogMicrosoftAccountSkinBinding =
        DialogMicrosoftAccountSkinBinding.inflate(layoutInflater)
    private val renderer: SkinRenderer

    private var selectedSkinFile: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var capes: List<MinecraftProfileResponseCape> = emptyList()
    private var capeLoading = false
    private val capeTextures = ConcurrentHashMap<String, Bitmap>()

    init {
        setContentView(binding.root)
        setCancelable(false)

        renderer = SkinRenderer(context)
        binding.skinView.setRenderer(renderer, 5f)
        context.restoreSkinSwitches(renderer)

        // Button listeners
        binding.skinFilePick.setOnClickListener(this)
        binding.upload.setOnClickListener(this)
        binding.resetSkinBtn.setOnClickListener(this)
        binding.hideCapeBtn.setOnClickListener(this)
        binding.positive.setOnClickListener(this)
    }

    override fun show() {
        val width = getScreenWidth()
        var height = getScreenHeight()
        height = if (height * 2 < width) {
            WindowManager.LayoutParams.MATCH_PARENT
        } else {
            height * 2 / 3
        }
        window?.setLayout(width * 2 / 3, height)
        super.show()
        binding.skinView.onResume()
        detectCurrentModel()
        refreshPreview()
        loadCapes()
    }

    override fun dismiss() {
        binding.skinView.onPause()
        scope.cancel()
        super.dismiss()
    }

    private fun refreshPreview() {
        val texture = accountListItem.texture.get()
        if (texture != null && texture.size >= 2) {
            renderer.setTexture(
                texture[0],
                texture[1]
            )
        }
    }

    /**
     * Detect the current skin model (classic or slim) from the loaded skin texture
     * and update the radio button accordingly.
     */
    private fun detectCurrentModel() {
        val texture = accountListItem.texture.get()
        val skinBitmap = texture?.getOrNull(0) ?: return
        try {
            val normalized = NormalizedSkin(skinBitmap)
            if (normalized.isSlim) {
                binding.modelSlim.isChecked = true
            } else {
                binding.modelClassic.isChecked = true
            }
        } catch (_: InvalidSkinException) {
            // Fallback: default to classic if skin can't be analyzed
            binding.modelClassic.isChecked = true
        }
    }

    /**
     * Load a local skin file into the 3D preview and auto-detect model.
     */
    private fun updatePreviewFromFile(filePath: String) {
        try {
            val skinImg: Bitmap = BitmapFactory.decodeFile(filePath)
                ?: return
            val normalized = NormalizedSkin(skinImg)
            // Update model radio to match detected model
            if (normalized.isSlim) {
                binding.modelSlim.isChecked = true
            } else {
                binding.modelClassic.isChecked = true
            }
            // Update 3D preview: new skin, keep current cape
            val currentCape = accountListItem.texture.get()?.getOrNull(1)
            renderer.setTexture(normalized.normalizedTexture, currentCape)
        } catch (_: Exception) {
            // Ignore preview errors
        }
    }

    private fun loadCapes() {
        scope.launch {
            try {
                val profile = account.profile
                capes = profile.map { it.capes.filterNotNull() }.orElse(emptyList())
                withContext(Dispatchers.Main) {
                    buildCapeList()
                }
            } catch (e: AuthenticationException) {
                LOG.log(Level.WARNING, "Failed to load capes", e)
            }
        }
    }

    private fun buildCapeList() {
        binding.capeListLayout.removeAllViews()
        if (capes.isEmpty()) {
            val noCapes = FCLTextView(context)
            noCapes.text = context.getString(R.string.account_cape_none)
            noCapes.setPadding(8, 4, 8, 4)
            binding.capeListLayout.addView(noCapes)
            return
        }

        val density = context.resources.displayMetrics.density
        val inflater = LayoutInflater.from(context)
        // 卡片底色为固定的浅/深灰，文字取亮暗模式的黑/白，避免跟随主色反色后与底色撞色
        val textColor = ThemeEngine.getSystemAutoTint(context)
        val stateColor = ColorUtils.setAlphaComponent(textColor, 0x99)
        for (cape in capes) {
            val item = ItemAccountCapeBinding.inflate(inflater, binding.capeListLayout, false)
            val active = cape.state == "ACTIVE"
            item.capeName.text = if (cape.alias.isNullOrEmpty()) cape.id else cape.alias
            item.capeName.setTextColor(textColor)
            item.capeState.setTextColor(stateColor)
            item.capeState.visibility = if (active) View.VISIBLE else View.GONE
            applySelectableItemStyle(context, item.root, null, active, density)
            item.root.setOnClickListener {
                activateCape(cape.id)
            }
            loadCapePreview(cape, item.capePreview)
            binding.capeListLayout.addView(item.root)
        }
    }

    /** 异步加载披风正面缩略图，加载失败时保持空白占位 */
    private fun loadCapePreview(cape: MinecraftProfileResponseCape, imageView: FCLImageView) {
        scope.launch {
            val texture = fetchCapeTexture(cape.url) ?: return@launch
            val front = runCatching { cropCapeFront(texture) }.getOrNull() ?: return@launch
            withContext(Dispatchers.Main) {
                imageView.setImageDrawable(
                    // 贴图为像素画，关闭过滤避免放大后发虚
                    BitmapDrawable(context.resources, front).apply { isFilterBitmap = false }
                )
            }
        }
    }

    /** 下载披风贴图并缓存，列表缩略图与 3D 预览共用同一份数据 */
    private suspend fun fetchCapeTexture(url: String): Bitmap? {
        capeTextures[url]?.let { return it }
        return try {
            val conn = URL(url).openConnection()
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            BitmapFactory.decodeStream(conn.getInputStream())
                ?.also { capeTextures[url] = it }
        } catch (e: Exception) {
            LOG.log(Level.WARNING, "Failed to load cape texture", e)
            null
        }
    }

    /** 截取披风贴图正面区域（标准 64×32 贴图为 (1,1) 起点、10×16 大小），非标准尺寸按比例换算 */
    private fun cropCapeFront(texture: Bitmap): Bitmap {
        val scale = texture.width / 64f
        val x = (1 * scale).roundToInt().coerceIn(0, texture.width - 1)
        val y = (1 * scale).roundToInt().coerceIn(0, texture.height - 1)
        val width = (10 * scale).roundToInt().coerceIn(1, texture.width - x)
        val height = (16 * scale).roundToInt().coerceIn(1, texture.height - y)
        return Bitmap.createBitmap(texture, x, y, width, height)
    }

    private fun activateCape(capeId: String) {
        if (capeLoading) return
        // Save current skin to restore after cape change
        val currentSkin = renderer.texture[0]
        val capeUrl = capes.find { it.id == capeId }?.url
        capeLoading = true
        setLoading(true)
        scope.launch {
            try {
                account.showCape(capeId)
                // Load cape bitmap from URL for immediate preview update
                val capeBitmap = capeUrl?.let { fetchCapeTexture(it) }
                withContext(Dispatchers.Main) {
                    capeLoading = false
                    setLoading(false)
                    // Update preview: keep skin, set new cape
                    if (currentSkin != null) {
                        renderer.setTexture(currentSkin, capeBitmap)
                    }
                    Toast.makeText(context, R.string.account_cape_activated, Toast.LENGTH_SHORT)
                        .show()
                    loadCapes()
                }
            } catch (e: Exception) {
                LOG.log(Level.WARNING, "Failed to activate cape", e)
                withContext(Dispatchers.Main) {
                    capeLoading = false
                    setLoading(false)
                    showError(e)
                }
            }
        }
    }

    private fun hideCape() {
        if (capeLoading) return
        // Save current skin to restore after cape change
        val currentSkin = renderer.texture[0]
        capeLoading = true
        setLoading(true)
        scope.launch {
            try {
                account.hideCape()
                withContext(Dispatchers.Main) {
                    capeLoading = false
                    setLoading(false)
                    // Update preview: keep skin, remove cape
                    if (currentSkin != null) {
                        renderer.setTexture(currentSkin, null)
                    }
                    Toast.makeText(context, R.string.account_cape_hidden, Toast.LENGTH_SHORT).show()
                    loadCapes()
                }
            } catch (e: Exception) {
                LOG.log(Level.WARNING, "Failed to hide cape", e)
                withContext(Dispatchers.Main) {
                    capeLoading = false
                    setLoading(false)
                    showError(e)
                }
            }
        }
    }

    private fun uploadFromFile() {
        val filePath = selectedSkinFile
        if (filePath == null) {
            Toast.makeText(context, R.string.account_skin_no_file_selected, Toast.LENGTH_SHORT)
                .show()
            return
        }

        setLoading(true)
        scope.launch {
            try {
                val skinImg: Bitmap = BitmapFactory.decodeFile(filePath)
                    ?: throw InvalidSkinException("Failed to read skin image")
                val skin = NormalizedSkin(skinImg)
                val detectedModel = if (skin.isSlim) "slim" else "classic"
                LOG.info("Uploading skin [$filePath], model [$detectedModel]")

                account.uploadSkin(detectedModel, File(filePath).toPath())

                withContext(Dispatchers.Main) {
                    setLoading(false)
                    // Update model radio to match detected model
                    if (detectedModel == "slim") {
                        binding.modelSlim.isChecked = true
                    } else {
                        binding.modelClassic.isChecked = true
                    }
                    Toast.makeText(context, R.string.account_skin_uploaded, Toast.LENGTH_SHORT)
                        .show()
                    accountListItem.refreshSkinBinding()
                    // Don't call refreshPreview() here — the binding resets to fallback
                    // before async fetch completes. The preview from updatePreviewFromFile()
                    // already shows the correct uploaded skin.
                }
            } catch (e: Exception) {
                LOG.log(Level.WARNING, "Failed to upload skin", e)
                withContext(Dispatchers.Main) {
                    setLoading(false)
                    showError(e)
                }
            }
        }
    }

    private fun resetSkin() {
        setLoading(true)
        scope.launch {
            try {
                account.resetSkin()

                withContext(Dispatchers.Main) {
                    setLoading(false)
                    Toast.makeText(context, R.string.account_skin_reset_done, Toast.LENGTH_SHORT)
                        .show()
                    accountListItem.refreshSkinBinding()
                    refreshPreview()
                }
            } catch (e: Exception) {
                LOG.log(Level.WARNING, "Failed to reset skin", e)
                withContext(Dispatchers.Main) {
                    setLoading(false)
                    showError(e)
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progress.visibility = if (loading) View.VISIBLE else View.GONE
        binding.upload.isEnabled = !loading
        binding.resetSkinBtn.isEnabled = !loading
        binding.hideCapeBtn.isEnabled = !loading
        // Disable cape list buttons during loading
        for (i in 0 until binding.capeListLayout.childCount) {
            binding.capeListLayout.getChildAt(i).isEnabled = !loading
        }
    }

    private fun showError(e: Exception) {
        val builder = FCLAlertDialog.Builder(context)
        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
        builder.setMessage(
            com.tungsten.fcl.setting.Accounts.localizeErrorMessage(context, e)
        )
        builder.setNegativeButton(
            context.getString(R.string.dialog_positive),
            null
        )
        builder.create().show()
    }

    override fun onClick(view: View?) {
        when (view) {
            binding.skinFilePick -> {
                MainActivity.getInstance().fileLauncher.launchSingleSelection(
                    null,
                    listOf(".png")
                ) { result ->
                    val file = result?.get(0)?.toFile(context, File(FCLPath.CACHE_DIR))
                    if (file != null) {
                        selectedSkinFile = file.absolutePath
                        binding.skinFilePath.text = file.name
                        updatePreviewFromFile(file.absolutePath)
                    }
                }
            }

            binding.upload -> uploadFromFile()
            binding.resetSkinBtn -> {
                val builder = FCLAlertDialog.Builder(context)
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
                builder.setMessage(context.getString(R.string.account_skin_reset_confirm))
                builder.setPositiveButton { resetSkin() }
                builder.setNegativeButton(null)
                builder.create().show()
            }

            binding.hideCapeBtn -> hideCape()
            binding.positive -> dismiss()
        }
    }
}
