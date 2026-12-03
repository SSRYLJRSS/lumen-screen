Add-Type @"
using System; using System.Text; using System.Runtime.InteropServices;
public class E {
 [DllImport("user32.dll")] public static extern bool EnumWindows(EnumProc cb, IntPtr l);
 public delegate bool EnumProc(IntPtr h, IntPtr l);
 [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
 [DllImport("user32.dll", CharSet=CharSet.Auto)] public static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
 [DllImport("user32.dll", CharSet=CharSet.Auto)] public static extern int GetClassName(IntPtr h, StringBuilder s, int n);
 [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
}
"@
$target = [uint32]$args[0]
$cb = [E+EnumProc]{ param($h,$l)
 $pid2=0; [void][E]::GetWindowThreadProcessId($h,[ref]$pid2)
 if($pid2 -eq $target){
   $t=New-Object System.Text.StringBuilder 512; [void][E]::GetWindowText($h,$t,512)
   $c=New-Object System.Text.StringBuilder 256; [void][E]::GetClassName($h,$c,256)
   Write-Output ("TOP hwnd="+$h+" pid="+$pid2+" vis="+[E]::IsWindowVisible($h)+" class="+$c+" title=["+$t+"]")
 }
 return $true
}
[void][E]::EnumWindows($cb,[IntPtr]::Zero)
