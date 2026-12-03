#!/usr/bin/env python3
"""Run the native SDK in a private disposable AVD; never select an existing device."""
import argparse,json,os,re,socket,subprocess,tempfile,time,uuid
from pathlib import Path
CHECKS=['initial_store_state','dry_run_no_io','consent_denied_no_io','native_google_no_io','unmatched_no_analytics','positive_utms','campaign_event_count','campaign_event_parameters','campaign_properties','repeated_delivery_deduplicated','sdk_recreation_preserves_claim','request_scope_and_stable_uuid','identity_persisted']
def main():
 parser=argparse.ArgumentParser(description=__doc__)
 parser.add_argument('--sdk',type=Path,required=True);parser.add_argument('--apk',type=Path,required=True);parser.add_argument('--output',type=Path,required=True)
 parser.add_argument('--image',default='system-images;android-36;google_apis_ps16k;arm64-v8a')
 args=parser.parse_args();args.output.mkdir(parents=True,exist_ok=True)
 report={'status':'failed','realTenant':False,'productionModified':False,'mode':'native-sdk-synthetic-http','image':args.image}
 owned=None;process=None;stage='prerequisites';serial=None
 def command(parts,timeout=30,check=True,**kw):
  return subprocess.run([str(x) for x in parts],text=True,capture_output=True,timeout=timeout,check=check,**kw)
 adb=args.sdk/'platform-tools/adb';package='ai.bridgee.internal.runtime'
 def device(*parts,timeout=20,check=True):return command([adb,'-s',serial,*parts],timeout=timeout,check=check)
 try:
  if not args.apk.is_file() or not (args.sdk/args.image.replace(';','/')).is_dir():raise RuntimeError('fixture_prerequisite_missing')
  for port in range(5560,5600,2):
   probes=[]
   try:
    for candidate in [port,port+1]:
     sock=socket.socket();probes.append(sock);sock.bind(('127.0.0.1',candidate))
    serial=f'emulator-{port}';break
   except OSError:pass
   finally:
    for sock in probes:sock.close()
  if serial is None:raise RuntimeError('owned_emulator_port_unavailable')
  with tempfile.TemporaryDirectory(prefix='bridgee-owned-avd-') as owned:
   owned=Path(owned);env={**os.environ,'ANDROID_AVD_HOME':str(owned)};name='BridgeeRuntime'+uuid.uuid4().hex
   stage='create_owned_avd'
   created=command([args.sdk/'cmdline-tools/latest/bin/avdmanager','create','avd','--name',name,'--device','medium_phone','--package',args.image,'--path',owned/'device.avd'],timeout=45,input='no\n',env=env)
   (args.output/'avd-create.log').write_text(created.stdout+created.stderr)
   config=owned/'device.avd/config.ini';values={line.split('=',1)[0]:line.split('=',1)[1] for line in config.read_text().splitlines() if '=' in line}
   values.update({'disk.dataPartition.size':'1G','hw.ramSize':'1536','hw.lcd.width':'720','hw.lcd.height':'1280','hw.lcd.density':'320','hw.keyboard':'yes'})
   config.write_text(''.join(f'{k}={v}\n' for k,v in values.items()))
   stage='boot_owned_emulator';print(stage,flush=True)
   with (args.output/'emulator.log').open('w') as log:
    process=subprocess.Popen([str(args.sdk/'emulator/emulator'),'-avd',name,'-port',str(port),'-no-window','-no-audio','-no-boot-anim','-no-snapshot','-gpu','swiftshader_indirect','-memory','1536','-cores','2'],env=env,stdout=log,stderr=subprocess.STDOUT)
    try:
     deadline=time.monotonic()+240
     while True:
      if process.poll() is not None:raise RuntimeError('owned_emulator_exited')
      boot=device('shell','getprop','sys.boot_completed',check=False)
      if boot.returncode==0 and boot.stdout.strip()=='1':break
      if time.monotonic()>deadline:raise RuntimeError('owned_emulator_boot_timeout')
      time.sleep(1)
     stage='wait_for_virtual_connectivity';print(stage,flush=True)
     device('shell','svc','wifi','enable');device('shell','svc','data','enable')
     deadline=time.monotonic()+120
     while True:
      connectivity=device('shell','dumpsys','connectivity').stdout
      if re.search(r'Active default network:\s*\d+',connectivity):break
      if time.monotonic()>deadline:
       (args.output/'connectivity-timeout.log').write_text(connectivity[-40000:])
       raise RuntimeError('owned_emulator_connectivity_timeout')
      time.sleep(1)
     report['virtualDefaultNetworkReady']=True
     stage='install_owned_app';device('install',str(args.apk.resolve()),timeout=60)
     for replay in [False,True]:
      stage='replay_after_process_restart' if replay else 'first_runtime'
      print(stage,flush=True)
      device('shell','am','force-stop',package)
      device('shell','run-as',package,'rm','-f','files/runtime.json')
      device('shell','am','start','-W','-n',package+'/.RuntimeActivity','--ez','replay',str(replay).lower(),timeout=30)
      deadline=time.monotonic()+70;observed=None
      while time.monotonic()<deadline:
       result=device('shell','run-as',package,'cat','files/runtime.json',check=False)
       if result.returncode==0:
        if len(result.stdout)>8192:raise RuntimeError('fixture_report_too_large')
        try:observed=json.loads(result.stdout)
        except json.JSONDecodeError:
         (args.output/'unparsed-fixture-report.txt').write_text(result.stdout[:8192]);raise
        break
       time.sleep(.5)
      if observed is None:raise RuntimeError('fixture_report_timeout')
      (args.output/('replay.json' if replay else 'first.json')).write_text(json.dumps(observed,indent=2)+'\n')
      if observed.get('status')!='passed' or observed.get('checks')!=CHECKS or observed.get('replay') is not replay:raise RuntimeError('native_runtime_contract_failed')
     report.update(status='passed',contractsPerLaunch=len(CHECKS),processRestartReplay=True)
    finally:
     if process.poll() is None:
      pid=device('shell','pidof',package,check=False).stdout.strip()
      if pid.isdigit():
       logs=device('logcat','-d','--pid',pid,check=False).stdout
       (args.output/'app-logcat.log').write_text(logs[-120000:])
      device('emu','kill',check=False)
      try:process.wait(timeout=15)
      except subprocess.TimeoutExpired:process.terminate();process.wait(timeout=10)
     report['ownedEmulatorStopped']=process.poll() is not None
   report['ownedAvdRemoved']=True
 except Exception as error:
  report.update(status='failed',failedStage=stage,errorType=type(error).__name__)
  if isinstance(error,RuntimeError):report['errorCode']=str(error)
  if isinstance(error,subprocess.CalledProcessError):(args.output/'command-error.log').write_text((error.stderr or '')[-10000:])
 finally:
  if process is not None and process.poll() is None:process.terminate();process.wait(timeout=15)
  if process is not None:report['ownedEmulatorStopped']=process.poll() is not None
  if owned is not None:report['ownedAvdRemoved']=not Path(owned).exists()
  (args.output/'status.json').write_text(json.dumps(report,indent=2)+'\n')
 print(json.dumps(report));return 0 if report['status']=='passed' else 1
if __name__=='__main__':raise SystemExit(main())
