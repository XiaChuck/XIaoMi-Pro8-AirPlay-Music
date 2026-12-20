# Read only. Print matched event labels, never raw log lines or speech.
param([string]$Serial,[string]$Adb="adb",[switch]$SelfTest)
$events=[ordered]@{
 'voice controller'='PlaybackControllerOperation.*onProcess'
 'next intent'='PlaybackController\.Next\b|playbackControl=NEXT\b|getPlayControl=NEXT\b'
 'previous intent'='PlaybackController\.Prev\b|getPlayControl=PREV\b'
 'third party foreground yes'='thirdPartyAppForeground=true'
 'third party foreground no'='thirdPartyAppForeground=false'
 'stock music selected'='getSource=(AUDIO_SOURCE_)?MUSIC\b'
 'PRO8 foreground detected'='current package (is )?com\.plx\.lx04cast\.pro8\b'
 'SDK selects PRO8'='set current client package to com\.plx\.lx04cast\.pro8\b'
 'launcher selects stock'='ThirdPartyAppProxy package com\.xiaomi\.micolauncher,'
 'launcher selects PRO8'='ThirdPartyAppProxy package com\.plx\.lx04cast\.pro8,'
 'stock foreground fallback'='current package by default com\.xiaomi\.micolauncher'
 'third party next'='ThirdPartyAppProxy.*dispatch next'
 'SDK missing client'='current client package not set'
 'PRO8 registered'='Mico callback active=true'
 'PRO8 SDK skip submitted'='Mico (next|previous) submitted=true'
 'PRO8 SDK skip rejected'='Mico (next|previous) submitted=false'
 'local voice control'='Local fallback (next|previous|pause|play) submitted=true'
 'media session skip'='MediaSession onSkipTo(Next|Previous)'
 'phone control unavailable'='No sender remote control available for (nextitem|previtem)'
 'phone accepted'='(nextitem|previtem|pause|play) -> (HTTP/[0-9.]+ )?2\d\d'
}
function Get-RouteEvent([string]$Line){
 foreach($label in $events.Keys){if($Line -match $events[$label]){$label}}
}
if($SelfTest){
 if((Get-RouteEvent 'thirdPartyAppForeground=false') -ne 'third party foreground no'){throw 'foreground'}
 if((Get-RouteEvent 'Mico next submitted=true') -ne 'PRO8 SDK skip submitted'){throw 'SDK'}
 if(Get-RouteEvent 'unrelated text'){throw 'filter'}
 'OK';return
}
if(!$Serial){throw 'Provide -Serial'}
$device=@('-s',$Serial)
if((& $Adb @device shell getprop ro.product.model) -notmatch 'X08A'){throw 'Check X08A connection'}
& $Adb @device logcat -v time -T 1 -s MICO.video:I MICO.policy:I MICO.ope:I Pro8Voice:I CastBayDacp:I LX04Coordinator:I | ForEach-Object {
 $line=$_
 foreach($event in (Get-RouteEvent $line)){"$(Get-Date -Format HH:mm:ss) $event"}
}
