package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxTone

/**
 * A dialog for one whole number. What is typed is kept when the phone is turned. The words under the field say what is
 * wrong, and Save stays off until nothing is.
 *
 * @param error null when [text] can be saved, otherwise what to tell the user
 * @param allowEmpty an empty field is a valid answer (no limit)
 */
@Composable
fun NumberDialog(
    title: String,
    text: String?,
    label: String,
    unit: String,
    initial: String,
    help: String,
    error: (String) -> String?,
    saveText: String = "Save",
    icon: ImageVector? = null,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    val problem = error(draft)
    CxDialog(
        onDismissRequest = onClose, title = title, text = text, icon = icon, tone = CxTone.ACCENT,
        content = {
            CxNumberField(
                label = label,
                value = draft,
                onValueChange = { draft = it },
                unit = unit,
                hint = problem ?: help,
                isError = problem != null,
                placeholder = "",
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        CxButton(saveText, onClick = { onSave(draft) }, enabled = problem == null, modifier = Modifier.fillMaxWidth())
        CxButton("Cancel", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}
