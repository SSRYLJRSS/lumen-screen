Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
$u = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Policies\System'
Write-Output ('EnableLUA=' + $u.EnableLUA + ' ConsentPromptBehaviorAdmin=' + $u.ConsentPromptBehaviorAdmin + ' PromptOnSecureDesktop=' + $u.PromptOnSecureDesktop)
$root = [System.Windows.Automation.AutomationElement]::RootElement
$cond = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, 'Android Studio Setup')
$w = $root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cond)
if (-not $w) { Write-Output 'WINDOW_NOT_FOUND'; exit }
Write-Output ('WINDOW: ' + $w.Current.Name + ' class=' + $w.Current.ClassName + ' pid=' + $w.Current.ProcessId)
$all = $w.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
foreach ($e in $all) {
  $ct = $e.Current.ControlType.ProgrammaticName
  if ($ct -in @('ControlType.Button','ControlType.Text','ControlType.Edit','ControlType.RadioButton','ControlType.CheckBox')) {
    $nm = $e.Current.Name -replace "`r?`n", ' '
    Write-Output ($ct + ' | name=[' + $nm + '] autoId=[' + $e.Current.AutomationId + '] offscreen=' + $e.Current.IsOffscreen)
  }
}
