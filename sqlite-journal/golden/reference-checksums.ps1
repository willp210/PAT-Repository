# Independent .NET reference for the reviewed binary framing. Prints, never rewrites fixtures.
$ErrorActionPreference = 'Stop'
$strictUtf8 = New-Object System.Text.UTF8Encoding($false, $true)
function U32([uint32]$value) { $b = [BitConverter]::GetBytes($value); if ([BitConverter]::IsLittleEndian) { [Array]::Reverse($b) }; return ,$b }
function I64([long]$value) { $b = [BitConverter]::GetBytes($value); if ([BitConverter]::IsLittleEndian) { [Array]::Reverse($b) }; return ,$b }
function LengthFrame([byte[]]$value) { return ,([byte[]]((I64 $value.Length) + $value)) }
function TextBytes([string]$value) { return ,(LengthFrame $strictUtf8.GetBytes($value)) }
function Hash([byte[]]$value) { $sha = [Security.Cryptography.SHA256]::Create(); try { return ,$sha.ComputeHash($value) } finally { $sha.Dispose() } }
function Hex([byte[]]$value) { return [BitConverter]::ToString($value).Replace('-', '').ToLowerInvariant() }
$omega = [char]0x03a9
$emoji = [char]::ConvertFromUtf32(0x1f600)
$identity = Hash ([byte[]]((TextBytes 'PAT/JOURNAL-IDENTITY/v1') +
    (TextBytes '12345678-1234-4234-8234-123456789abc') + (TextBytes 'REAL_UTC') +
    (TextBytes 'FICTIONAL_ONLY') + (I64 -123) + (U32 987654321) + (TextBytes "synthetic-$omega-$emoji")))
$genesis = Hash ([byte[]]((TextBytes 'PAT/BATCH-GENESIS/v1') + $identity))
$fixture = Join-Path $PSScriptRoot '../../storage-contract/golden/real-registration-batch-v1.json'
$fixtureLines = [IO.File]::ReadAllLines((Resolve-Path -LiteralPath $fixture), $strictUtf8)
if ($fixtureLines.Length -ne 1 -or [string]::IsNullOrWhiteSpace($fixtureLines[0])) {
    throw 'Expected exactly one nonblank canonical fixture record.'
}
$firstText = $fixtureLines[0]
$secondText = $firstText.Replace('fictional-a', 'fictional-b').Replace('Fictional A', "Fictional $omega $emoji").Replace('command-1', 'command-2').Replace('"sequence":"1"', '"sequence":"2"').Replace('123456789', '123456790')
function BatchHash([long]$number, [long]$sequence, [byte[]]$previous, [byte[]]$payload) {
    return ,(Hash ([byte[]]((TextBytes 'PAT/BATCH-CHECKSUM/v1') + $identity + (I64 $number) +
        (I64 $sequence) + (I64 1) + (U32 1) + $previous + (LengthFrame $payload))))
}
$first = BatchHash 1 1 $genesis $strictUtf8.GetBytes($firstText)
$second = BatchHash 2 2 $first $strictUtf8.GetBytes($secondText)
"identity=$(Hex $identity)"
"genesis=$(Hex $genesis)"
"batch1=$(Hex $first)"
"batch2=$(Hex $second)"
