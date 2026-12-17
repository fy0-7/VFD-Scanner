package com.faisal.vfdscanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faisal.vfdscanner.data.UpdateCode

/** Three boxes V[__.__] - F[__.__] - L[__.__]; the value is saved joined as V00.00-F00.00-L00.00. */
@Composable
fun UpdateCodeFields(value: UpdateCode, onChange: (UpdateCode) -> Unit, title: String = "Update code") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            @Composable fun box(letter: String, text: String, set: (String) -> Unit) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { set(it.filter { c -> c.isDigit() || c == '.' }.take(7)) },
                    prefix = { Text(letter, fontWeight = FontWeight.Bold) },
                    placeholder = { Text("00.00", color = Color.LightGray) },
                    singleLine = true,
                    isError = text.isNotBlank() && !UpdateCode.PART.matches(text),
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 16.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            box("V", value.v) { onChange(value.copy(v = it)) }
            Text("-", fontWeight = FontWeight.Bold)
            box("F", value.f) { onChange(value.copy(f = it)) }
            Text("-", fontWeight = FontWeight.Bold)
            box("L", value.l) { onChange(value.copy(l = it)) }
        }
        when {
            value.isComplete -> Text("Saved as ${value.joined()}", fontSize = 13.sp, color = Color.Gray)
            !value.isEmpty -> Text("Fill all three boxes, e.g. 12.05", fontSize = 13.sp, color = Amber)
        }
    }
}
