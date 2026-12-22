package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.sections.CartridgeActions
import com.jwoglom.controlx2.shared.enums.BasalStatus

// Kept by these names because the snapshot tests call them.

@Preview(showBackground = true)
@Composable
fun CartridgeActionsMenuScreenPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    CartridgeActions(sendPumpCommands = { _, _ -> }, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
fun CartridgeWorkflowScreenPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _fillTubingMenuState = true, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
fun ChangeCartridgeWorkflowScreenPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _changeCartridgeMenuState = true, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
fun FillTubingWorkflowScreenPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _fillTubingMenuState = true, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
fun FillCannulaWorkflowScreenPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _fillCannulaMenuState = true, navigateBack = {})
}
