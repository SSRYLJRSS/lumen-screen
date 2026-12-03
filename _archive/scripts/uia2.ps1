Add-Type @"
using System;
using System.Text;
using System.Runtime.InteropServices;
public class W {
  [DllImport("user32.dll", CharSet=CharSet.Auto)] public static extern IntPtr FindWindow(string c, string n);
  [DllImport("user32.dll")] public static extern bool EnumChildWindows(IntPtr h, EnumChildProc cb, IntPtr l);
  public delegate bool EnumChildProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll", CharSet=CharSet.Auto)] public static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll", CharSet=CharSet.Auto)] public static extern int GetClassName(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] public static extern int GetDlgCtrlID(IntPtr h);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
}
"@
$h = [W]::FindWindow($null, 'Android Studio Setup')
Write-Output ("HWND=" + $h)
if ($h -eq [IntPtr]::Zero) { Write-Output 'NO_WINDOW'; exit }
$cb = [W+EnumChildProc]{
  param($c, $l)
  $sb = New-Object System.Text.StringBuilder 1024
  [void][W]::GetWindowText($c, $sb, 1024)
  $cn = New-Object System.Text.StringBuilder 256
  [void][W]::GetClassName($c, $cn, 256)
  Write-Output ("CHILD hwnd=" + $c + " id=" + [W]::GetDlgCtrlID($c) + " class=" + $cn + " vis=" + [W]::IsWindowVisible($c) + " text=[" + $sb.ToString() + "]")
  return $true
}
[void][W]::EnumChildWindows($h, $cb, [IntPtr]::Zero)
