import http from 'k6/http';
import crypto from 'k6/crypto';
import { check } from 'k6';
import { Trend, Rate } from 'k6/metrics';
import exec from 'k6/execution';
const completion = new Trend('payment_complete_ms',true);
const ok = new Rate('payments_completed');
const rate=Number(__ENV.RATE || 8);
export const options={scenarios:{payments:{executor:'constant-arrival-rate',rate,timeUnit:'1s',
    duration:__ENV.DURATION || '5m',preAllocatedVUs:48,maxVUs:60}},thresholds:{
    payments_completed:['rate>=0.99'],payment_complete_ms:['p(99)<5000'],dropped_iterations:['count==0']}};
export default function(){
    const ref=__ENV.RUN+'-'+exec.scenario.iterationInTest;
    const path='/v1/payments';
    const body=JSON.stringify({clientReference:ref,payer:{bank:'ALPHA',accountId:__ENV.PAYER},
        payee:{bank:'BETA',accountId:__ENV.PAYEE},amountMinor:100,currency:'USD'});
    const issued=new Date().toISOString();
    const signature=crypto.hmac('sha256',__ENV.CLIENT_SECRET,['POST',path,issued,crypto.sha256(body,'hex')].join('\n'),'base64');
    const res=http.post((__ENV.BASE_URL || 'http://127.0.0.1:18080')+path,body,{headers:{'Content-Type':'application/json','X-Client-Id':'demo-psp',
        'Idempotency-Key':ref,'X-Timestamp':issued,'X-Signature':signature,'Prefer':'wait=5'}});
    const success=check(res,{'terminal completed':r=>r.status===200 && r.json('status')==='COMPLETED'});
    ok.add(success);
    if(success) completion.add(res.timings.duration);
}
