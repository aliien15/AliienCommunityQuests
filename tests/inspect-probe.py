"""Check the standalone probe artifact before it is sent to matrix runners."""
from pathlib import Path
from zipfile import ZipFile

with ZipFile('target/QuestsProbe.jar') as jar:
    assert jar.read('plugin.yml') == Path('tests/probe/plugin.yml').read_bytes()
    assert b'main: probe.QuestsProbe' in jar.read('plugin.yml').splitlines()
    assert b'depend: [AliienCommunityQuests]' in jar.read('plugin.yml').splitlines()
    assert {name for name in jar.namelist() if name.endswith('.class')} == {'probe/QuestsProbe.class'}
