package com.tungsten.fcl.ui.download.common

import android.content.Context
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.tungsten.fcl.R
import com.tungsten.fcl.databinding.DialogDependencySelectionBinding
import com.tungsten.fcl.databinding.DialogDependencySelectionItemBinding
import com.tungsten.fclcore.mod.ModDependenciesResolver
import com.tungsten.fcllibrary.component.dialog.FCLDialog
import com.tungsten.fcllibrary.component.view.FCLCheckBox
import com.tungsten.fcllibrary.component.view.FCLTextView
import com.tungsten.fcllibrary.util.ConvertUtils

/**
 * 前置选择对话框：解析阶段展示进度，结果阶段列出必需前置（锁定勾选）
 * 与可选前置（默认不选，勾选后随附其必需前置）。
 */
class DependencySelectionDialog(context: Context) : FCLDialog(context) {

    fun interface ConfirmListener {
        fun onConfirm(selected: List<ModDependenciesResolver.OptionalDependency>)
    }

    private val binding: DialogDependencySelectionBinding
    private val optionalChecks = mutableListOf<Pair<FCLCheckBox, ModDependenciesResolver.OptionalDependency>>()
    private var confirmListener: ConfirmListener? = null
    private var hasRequired = false

    init {
        setCancelable(true)
        window?.setLayout(ConvertUtils.dip2px(context, 400f), ViewGroup.LayoutParams.WRAP_CONTENT)
        binding = DialogDependencySelectionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.negative.setOnClickListener { dismiss() }
        binding.positive.setOnClickListener {
            val listener = confirmListener
            val selected = optionalChecks.filter { (check, _) -> check.isChecked }.map { (_, group) -> group }
            dismiss()
            listener?.onConfirm(selected)
        }
        showParsing()
    }

    /** 阶段一：显示解析进度，隐藏结果区与下载按钮 */
    fun showParsing() {
        binding.parsing.visibility = View.VISIBLE
        binding.scroll.visibility = View.GONE
        binding.note.visibility = View.GONE
        binding.positive.visibility = View.GONE
    }

    /** 阶段二：列出解析出的前置，必需前置锁定勾选，可选前置默认不选 */
    fun showResult(result: ModDependenciesResolver.SelectableResult, listener: ConfirmListener) {
        confirmListener = listener
        binding.listContainer.removeAllViews()
        optionalChecks.clear()
        hasRequired = result.requiredDependencies().isNotEmpty()
        addText(context.getString(R.string.mods_dependency_select_hint), alpha = 0.7f)
        if (hasRequired) {
            addText(context.getString(R.string.mods_dependency_required_group), bold = true, textSize = 14f)
            result.requiredDependencies().forEach { dependency ->
                addDependencyItem(
                    dependency.mod().title,
                    dependency.version().file().filename(),
                    checked = true,
                    enabled = false,
                    autoRequired = null
                )
            }
        }
        if (result.optionalDependencies().isNotEmpty()) {
            addText(context.getString(R.string.mods_dependency_optional_group), bold = true, textSize = 14f)
            result.optionalDependencies().forEach { optional ->
                val check = addDependencyItem(
                    optional.dependency().mod().title,
                    optional.dependency().version().file().filename(),
                    checked = false,
                    enabled = true,
                    autoRequired = optional.requiredDependencies().takeIf { it.isNotEmpty() }
                        ?.joinToString("、") { it.mod().title }
                )
                optionalChecks.add(check to optional)
            }
        }
        binding.parsing.visibility = View.GONE
        binding.scroll.visibility = View.VISIBLE
        binding.positive.visibility = View.VISIBLE
        showNotes(result)
        updatePositiveState()
    }

    private fun showNotes(result: ModDependenciesResolver.SelectableResult) {
        val notes = mutableListOf<String>()
        if (result.installedSkipped() > 0) {
            notes.add(context.getString(R.string.mods_installed_skipped_note, result.installedSkipped()))
        }
        if (result.failedTitles().isNotEmpty()) {
            notes.add(context.getString(R.string.mods_dependency_skipped_note, result.failedTitles().size))
        }
        binding.note.text = notes.joinToString("\n")
        binding.note.visibility = if (notes.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun addText(text: String, bold: Boolean = false, alpha: Float = 1f, textSize: Float = 12f) {
        val view = FCLTextView(context)
        view.text = text
        view.setTextColor(ContextCompat.getColor(context, R.color.primary_text))
        view.textSize = textSize
        view.alpha = alpha
        if (bold) {
            view.setTypeface(null, Typeface.BOLD)
        }
        val padding = ConvertUtils.dip2px(context, 8f)
        view.setPadding(0, padding, 0, 0)
        binding.listContainer.addView(
            view,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun addDependencyItem(
        title: String,
        filename: String,
        checked: Boolean,
        enabled: Boolean,
        autoRequired: String?
    ): FCLCheckBox {
        val item = DialogDependencySelectionItemBinding.inflate(
            LayoutInflater.from(context),
            binding.listContainer,
            false
        )
        item.title.text = title
        item.fileName.text = filename
        item.check.isChecked = checked
        item.check.isEnabled = enabled
        item.check.setOnCheckedChangeListener { _, _ -> updatePositiveState() }
        if (autoRequired == null) {
            item.autoRequired.visibility = View.GONE
        } else {
            item.autoRequired.text = context.getString(R.string.mods_dependency_auto_required) + "：" + autoRequired
            item.autoRequired.visibility = View.VISIBLE
        }
        binding.listContainer.addView(item.root)
        return item.check
    }

    private fun updatePositiveState() {
        val selected = hasRequired || optionalChecks.any { (check, _) -> check.isChecked }
        binding.positive.isEnabled = selected
        binding.positive.alpha = if (selected) 1f else 0.45f
    }
}
