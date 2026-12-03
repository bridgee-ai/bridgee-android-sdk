"""Check actual AGP consumer manifests after merging the release AAR."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent / 'manifest-consumer'
ANDROID = '{http://schemas.android.com/apk/res/android}'

def manifest(flavor):
    candidates = []
    for directory in ('merged_manifest', 'merged_manifests'):
        candidates.extend((ROOT / 'build/intermediates' / directory / (flavor + 'Debug')).glob('**/AndroidManifest.xml'))
    if len(candidates) != 1:
        raise AssertionError(f'Expected one merged manifest for {flavor}, found {candidates}')
    return ET.parse(candidates[0]).getroot()

class ConsumerManifest(unittest.TestCase):
    def test_customer_platform_defaults_are_preserved(self):
        merged = manifest('inherited')
        application = merged.find('application')
        self.assertNotIn(ANDROID + 'usesCleartextTraffic', application.attrib)
        self.assertNotIn(ANDROID + 'requestLegacyExternalStorage', application.attrib)
        self.assertEqual({item.get(ANDROID + 'name') for item in merged.findall('uses-permission')},
                         {'android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE'})

    def test_explicit_customer_restrictions_merge_without_overrides(self):
        application = manifest('strict').find('application')
        self.assertEqual(application.get(ANDROID + 'usesCleartextTraffic'), 'false')
        self.assertEqual(application.get(ANDROID + 'requestLegacyExternalStorage'), 'false')

if __name__ == '__main__':
    unittest.main()
