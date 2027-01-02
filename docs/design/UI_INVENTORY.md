# Карта интерфейса DP Call

[Стандарт и сценарии проверки](DESIGN.md) · [Документация](../README.md)

В основном приложении 117 файлов с Compose, 126 мест создания диалогов и 870 вызовов элементов управления по правилам [скрипта](../../scripts/check-docs.py). Учитываются кнопки, вкладки, поля, переключатели, чипы, пункты меню, жесты выбора и общие элементы DP Call. Повторяемые строки считаются по месту объявления. Вызов компонента и его реализация могут учитываться отдельно. Это указатель исходников, по нему нельзя судить о числе видимых кнопок или о прохождении проверок на телефоне.

Обновление после изменений в Kotlin выполняется командой `python3 scripts/check-docs.py --write`. Системные запросы Android, окна сторонних приложений и отдельный стенд QA находятся за пределами таблицы.

| Файл | Именованные компоненты | Диалоги | Элементы |
|---|---|---:|---:|
| [archive/ui/AgreementPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/AgreementPanel.kt) | AgreementPanel, AgreementReview | 0 | 4 |
| [archive/ui/ArchiveActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveActivity.kt) | композиция внутри экрана | 0 | 0 |
| [archive/ui/ArchiveAsrPanels.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveAsrPanels.kt) | ArchiveAsrStatus, ArchiveAsrDiagnosticDialog, ArchiveAsrQuarantineDialog, ArchiveAutoAsrSettingsDialog, ArchiveAsrQueuePanel | 3 | 18 |
| [archive/ui/ArchiveBackupControls.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveBackupControls.kt) | ArchiveBackupControls | 2 | 13 |
| [archive/ui/ArchiveBackupOperations.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveBackupOperations.kt) | BackupControls | 0 | 0 |
| [archive/ui/ArchiveComparisonDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveComparisonDialog.kt) | ArchiveComparisonDialog | 1 | 6 |
| [archive/ui/ArchiveGenerationControls.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveGenerationControls.kt) | ArchiveGenerationControls | 2 | 8 |
| [archive/ui/ArchiveGenerationOperations.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveGenerationOperations.kt) | GenerationControls | 0 | 0 |
| [archive/ui/ArchiveImportPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveImportPanel.kt) | ArchiveModeSelector, ArchiveImportPanel | 1 | 14 |
| [archive/ui/ArchivePendingOperations.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchivePendingOperations.kt) | PendingRecordingsDialog | 0 | 0 |
| [archive/ui/ArchivePendingRecordingsDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchivePendingRecordingsDialog.kt) | ArchivePendingRecordingsDialog | 1 | 6 |
| [archive/ui/ArchivePlaybackPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchivePlaybackPanel.kt) | ArchivePlaybackPanel | 0 | 8 |
| [archive/ui/ArchiveQuestionDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveQuestionDialog.kt) | ArchiveQuestionDialog | 1 | 5 |
| [archive/ui/ArchiveQueueActions.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveQueueActions.kt) | ArchiveBackgroundAsrConfirmation, ArchiveFinishedQueue, ArchiveSkipQueueConfirmation, ArchiveClearQueueConfirmation, ArchiveTranscriptionProgress | 3 | 8 |
| [archive/ui/ArchiveRecordingsPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveRecordingsPanel.kt) | ArchiveRecordingsPanel, TranscriptReader | 1 | 10 |
| [archive/ui/ArchiveScreenContent.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveScreenContent.kt) | ArchiveBody, ArchiveTopBar, Content | 2 | 42 |
| [archive/ui/ArchiveSearchPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveSearchPanel.kt) | transcriptSortLabel, transcriptSourceLabel, ArchiveSearchPanel | 0 | 10 |
| [archive/ui/ArchiveSoundPicker.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveSoundPicker.kt) | ArchiveSoundPicker | 1 | 7 |
| [archive/ui/ArchiveStorageDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveStorageDialog.kt) | StorageThresholdMenu, ArchiveStorageDialog | 1 | 6 |
| [archive/ui/ArchiveStorageOperations.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveStorageOperations.kt) | StorageDialog | 0 | 0 |
| [archive/ui/ArchiveSystemCallLinkDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveSystemCallLinkDialog.kt) | ArchiveSystemCallLinkDialog | 1 | 6 |
| [archive/ui/ArchiveSystemHistoryDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveSystemHistoryDialog.kt) | ArchiveSystemHistoryDialog | 2 | 21 |
| [archive/ui/ArchiveSystemHistoryOperations.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveSystemHistoryOperations.kt) | SystemCallRecordingLinkDialog, SystemHistoryDialog | 0 | 0 |
| [archive/ui/ArchiveTaskPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveTaskPanel.kt) | rememberTaskViewport, TaskSourceBack, ArchiveTaskPanel | 3 | 16 |
| [archive/ui/ArchiveTextExportControls.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveTextExportControls.kt) | ArchiveTextExportControls | 1 | 3 |
| [archive/ui/ArchiveTextExportOperations.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveTextExportOperations.kt) | TextExportControls | 0 | 0 |
| [archive/ui/ArchiveUnlockPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ArchiveUnlockPanel.kt) | ArchiveUnlockPanel | 0 | 6 |
| [archive/ui/AsrModelsActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/AsrModelsActivity.kt) | Content | 7 | 31 |
| [archive/ui/AudioNavigationDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/AudioNavigationDialog.kt) | AudioNavigationDialog | 3 | 13 |
| [archive/ui/CommunicationStatisticsDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/CommunicationStatisticsDialog.kt) | CommunicationStatisticsDialog | 1 | 4 |
| [archive/ui/CommunicationTopicsDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/CommunicationTopicsDialog.kt) | CommunicationTopicsDialog | 1 | 2 |
| [archive/ui/ContactContextDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ContactContextDialog.kt) | ContactContextDialog | 1 | 5 |
| [archive/ui/ContactQuestionDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ContactQuestionDialog.kt) | ContactQuestionDialog | 1 | 5 |
| [archive/ui/ContinuousTranscript.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ContinuousTranscript.kt) | ContinuousTranscript, PrepareParagraphs, ParagraphText | 0 | 0 |
| [archive/ui/ConversationComparisonDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ConversationComparisonDialog.kt) | ConversationComparisonDialog | 1 | 5 |
| [archive/ui/ConversationNotesDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ConversationNotesDialog.kt) | ConversationNotesDialog | 3 | 27 |
| [archive/ui/ConversationQuestionDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ConversationQuestionDialog.kt) | ConversationQuestionDialog, ConversationQuestionContent, availableLocalModels | 1 | 7 |
| [archive/ui/LocalLlmModelsActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/LocalLlmModelsActivity.kt) | Content | 2 | 13 |
| [archive/ui/PlaybackWaveformControl.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/PlaybackWaveformControl.kt) | PlaybackWaveformControl | 0 | 3 |
| [archive/ui/PrivateContactNotesDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/PrivateContactNotesDialog.kt) | PrivateContactNotesDialog | 3 | 10 |
| [archive/ui/PrivateTaskEditor.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/PrivateTaskEditor.kt) | PrivateChoice, PrivateTaskEditor | 1 | 13 |
| [archive/ui/ProtectedPeerHistoryDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/ProtectedPeerHistoryDialog.kt) | ProtectedPeerHistoryDialog | 3 | 14 |
| [archive/ui/RangeExportDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/RangeExportDialog.kt) | RangeExportDialog | 1 | 8 |
| [archive/ui/RecordingAuthorizationActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/RecordingAuthorizationActivity.kt) | Content | 0 | 5 |
| [archive/ui/RecordingLabelDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/RecordingLabelDialog.kt) | RecordingLabelDialog, RecordingLabelEvidence | 2 | 11 |
| [archive/ui/RelatedConversationsDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/RelatedConversationsDialog.kt) | RelatedConversationsDialog | 1 | 7 |
| [archive/ui/SavedSearchDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/SavedSearchDialog.kt) | SavedSearchButton, SearchDetails | 2 | 8 |
| [archive/ui/TranscriptCorrectionDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/TranscriptCorrectionDialog.kt) | TranscriptCorrectionDialog | 1 | 9 |
| [archive/ui/TranscriptDateFilter.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/TranscriptDateFilter.kt) | transcriptDateLabel, TranscriptDateFilter | 1 | 8 |
| [archive/ui/TranscriptMatchText.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/TranscriptMatchText.kt) | TranscriptMatchText, rememberTranscriptPreview, TranscriptResultText, StyledMatchText | 1 | 2 |
| [archive/ui/TranscriptVersionDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/TranscriptVersionDialog.kt) | TranscriptVersionDialog | 2 | 6 |
| [archive/ui/TranscriptWordReview.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/TranscriptWordReview.kt) | spokenText, TranscriptWordReview | 0 | 3 |
| [archive/ui/UnifiedHistoryDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/archive/ui/UnifiedHistoryDialog.kt) | UnifiedHistoryDialog | 1 | 20 |
| [call/IncomingWindow.kt](../../app/src/main/java/com/dpsmpx/dpcall/call/IncomingWindow.kt) | композиция внутри экрана | 0 | 0 |
| [carrier/CarrierCaptchaActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/carrier/CarrierCaptchaActivity.kt) | композиция внутри экрана | 0 | 0 |
| [carrier/CarrierPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/carrier/CarrierPanel.kt) | CarrierPanel | 0 | 7 |
| [telephony/ContactSimDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/ContactSimDialog.kt) | ContactSimDialog | 1 | 2 |
| [telephony/DialEntryActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/DialEntryActivity.kt) | композиция внутри экрана | 0 | 0 |
| [telephony/LocalScreeningActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/LocalScreeningActivity.kt) | Content | 1 | 9 |
| [telephony/ManagedCallsActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/ManagedCallsActivity.kt) | Content, CapabilityRow, ManagedCallCard, ManagedAudioControls | 3 | 23 |
| [telephony/ManagedPhone.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/ManagedPhone.kt) | ManagedPhone | 1 | 9 |
| [telephony/PhoneContactGroupDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/PhoneContactGroupDialog.kt) | PhoneContactGroupDialog | 1 | 7 |
| [telephony/PhoneContactsActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/PhoneContactsActivity.kt) | Content | 5 | 42 |
| [telephony/PreDialSimSelector.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/PreDialSimSelector.kt) | PreDialSimSelector | 0 | 3 |
| [telephony/RouteActionEpoch.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/RouteActionEpoch.kt) | rememberRouteEpoch | 0 | 0 |
| [telephony/ScreeningCatalogAction.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/ScreeningCatalogAction.kt) | ScreeningCatalogAction | 1 | 3 |
| [telephony/ScreeningDatasetAction.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/ScreeningDatasetAction.kt) | ScreeningDatasetAction, DatasetDialog, DatasetMetadata | 3 | 11 |
| [telephony/ScreeningImportAction.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/ScreeningImportAction.kt) | ScreeningImportAction | 1 | 3 |
| [telephony/SimDialDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/SimDialDialog.kt) | SimDialDialog | 0 | 14 |
| [telephony/SimSoundPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/SimSoundPanel.kt) | simLabel, simStatus, SimSoundPanel, SimReviewPrompt, SimSettingsReport | 3 | 13 |
| [telephony/SystemBlockAction.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/SystemBlockAction.kt) | SystemBlockAction, SystemBlockDialog | 2 | 8 |
| [telephony/SystemContactActions.kt](../../app/src/main/java/com/dpsmpx/dpcall/telephony/SystemContactActions.kt) | SystemContactActions | 3 | 9 |
| [ui/LiveWaveform.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/LiveWaveform.kt) | LiveWaveform | 0 | 0 |
| [ui/MainActivity.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/MainActivity.kt) | композиция внутри экрана | 0 | 0 |
| [ui/call/AutomaticForwardCountdown.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/AutomaticForwardCountdown.kt) | AutomaticForwardCountdown | 1 | 1 |
| [ui/call/CallActionControls.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallActionControls.kt) | ToggleAction, InCallControls, routeLabel, AudioRouteAction | 0 | 3 |
| [ui/call/CallManualExchange.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallManualExchange.kt) | SmsNudgeButton, ManualFallback, StepCard, SendButtons, OfferExchange, AnswerExchange | 1 | 10 |
| [ui/call/CallPresentation.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallPresentation.kt) | AddUnknownContact, TopBar, QualityChip, PulsingAvatar, StatusLine, CallTimer, ErrorCard | 1 | 6 |
| [ui/call/CallRecordingControls.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallRecordingControls.kt) | LocalRecordingControls | 1 | 6 |
| [ui/call/CallScreen.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallScreen.kt) | CallScreen | 1 | 5 |
| [ui/call/CallSoundDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallSoundDialog.kt) | soundName, activeSoundName, LiveSoundStatus, SoundReviewPrompt, CallSoundEditor, ChannelEditor, SoundOption, SoundCheck | 1 | 7 |
| [ui/call/CallWaveform.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallWaveform.kt) | CallWaveform | 0 | 4 |
| [ui/call/PhoneStage.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/PhoneStage.kt) | PhoneBackdrop, PhonePortrait, PhoneAction, PhoneStage, IncomingPage, CallerName | 0 | 4 |
| [ui/call/RnnoiseControls.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/RnnoiseControls.kt) | RnnoiseControls | 1 | 7 |
| [ui/call/RouteFallbackPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/RouteFallbackPanel.kt) | RouteFallbackPanel | 1 | 3 |
| [ui/call/VoicePreviewPanel.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/call/VoicePreviewPanel.kt) | VoicePreviewPanel, VoicePreviewControls | 0 | 5 |
| [ui/components/Avatar.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/components/Avatar.kt) | Avatar | 0 | 0 |
| [ui/components/Controls.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/components/Controls.kt) | ActionFlow, SectionLink, Disclosure, DpDialog, PageTitle | 1 | 4 |
| [ui/home/AboutDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/AboutDialog.kt) | AboutDialog, NoticeDialog | 2 | 5 |
| [ui/home/AutomaticForwardConsent.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/AutomaticForwardConsent.kt) | AutomaticForwardConsent | 0 | 6 |
| [ui/home/AutomaticReverseCountdown.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/AutomaticReverseCountdown.kt) | AutomaticReverseCountdown | 1 | 1 |
| [ui/home/BackupSection.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/BackupSection.kt) | BackupSection, PasswordField, ExportPasswordDialog, RestoreDialog, BackupPreviewDialog | 3 | 11 |
| [ui/home/ConnectionCheck.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/ConnectionCheck.kt) | ConnectionCheckDialog, CheckRow, NetworkTestDialog | 2 | 5 |
| [ui/home/ContactDetailsDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/ContactDetailsDialog.kt) | ContactDetailsDialog | 1 | 8 |
| [ui/home/ContactRouteDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/ContactRouteDialog.kt) | RouteModeMenu, ContactRouteGlobalSettings, ContactRouteDialog | 1 | 7 |
| [ui/home/DirectoryPhoneCard.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/DirectoryPhoneCard.kt) | DirectoryPhoneCard, DirectoryPhoneRow | 0 | 6 |
| [ui/home/FallbackReasonSettings.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/FallbackReasonSettings.kt) | FallbackReasonSettings, ReasonSwitch | 0 | 1 |
| [ui/home/HomeAdvancedSettings.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeAdvancedSettings.kt) | AdvancedSettings, TorBridgesSection | 0 | 17 |
| [ui/home/HomeCallLogRow.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeCallLogRow.kt) | CallLogRow | 0 | 2 |
| [ui/home/HomeContactComponents.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeContactComponents.kt) | OwnCodeCard, EmptyContacts, ContactItem, AddContactDialog, IncomingOfferDialog | 2 | 21 |
| [ui/home/HomeDirectoryItems.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeDirectoryItems.kt) | DirectorySearch | 0 | 5 |
| [ui/home/HomeExtras.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeExtras.kt) | QrDialog, FoundCodeDialog, InviteDialog, QrCodeDialog, rememberQrScanner | 2 | 8 |
| [ui/home/HomeLayoutSettings.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeLayoutSettings.kt) | HomeLayoutSettings, LayoutOption, HomeBlockOrderSettings | 0 | 9 |
| [ui/home/HomeNavigation.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeNavigation.kt) | HomeNavigation, HomeSectionLabel | 0 | 7 |
| [ui/home/HomeOnboarding.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeOnboarding.kt) | OnboardingStep, OnboardingDialog | 1 | 1 |
| [ui/home/HomePhoneActions.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomePhoneActions.kt) | PhoneTools | 0 | 2 |
| [ui/home/HomeReadiness.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeReadiness.kt) | ReadinessBanner, UpdateBanner | 0 | 3 |
| [ui/home/HomeRecentFilters.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeRecentFilters.kt) | HomeRecentFilters | 0 | 6 |
| [ui/home/HomeScreen.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeScreen.kt) | HomeScreen | 3 | 7 |
| [ui/home/HomeSettingsDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeSettingsDialog.kt) | SettingRow, SettingsMenu, SettingsDialog | 2 | 22 |
| [ui/home/HomeTopBar.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/HomeTopBar.kt) | HomeTopBar | 0 | 4 |
| [ui/home/IncomingSettings.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/IncomingSettings.kt) | IncomingSettings, Access, Channel | 1 | 3 |
| [ui/home/PeerBlockSettings.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/PeerBlockSettings.kt) | PeerBlockSettings, PeerBlockDialog | 3 | 10 |
| [ui/home/PeerLinkDialog.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/PeerLinkDialog.kt) | PeerLinkDialog | 1 | 4 |
| [ui/home/ReverseFallbackOffer.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/ReverseFallbackOffer.kt) | ReverseFallbackOffer | 0 | 2 |
| [ui/home/VendorSetup.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/home/VendorSetup.kt) | VendorSetupDialog | 1 | 3 |
| [ui/theme/Theme.kt](../../app/src/main/java/com/dpsmpx/dpcall/ui/theme/Theme.kt) | DPCallTheme | 0 | 0 |
