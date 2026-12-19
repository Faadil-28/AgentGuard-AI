const {chromium}=require('../.tools/browser/node_modules/playwright-core');
(async()=>{
const browser=await chromium.launch({channel:'chrome',headless:true});
try{
const p=await browser.newPage({viewport:{width:1440,height:950}});
p.setDefaultTimeout(8000);
const snap=async name=>{
 await p.waitForTimeout(900);
 console.log(name,(await p.locator('body').innerText()).slice(0,350));
 await p.screenshot({fullPage:true,path:'screenshots/'+name+'.png'});
};
await p.goto('http://127.0.0.1:8080/login');
await snap('login');
await p.locator('input[type=password]').fill(process.env.AGENTGUARD_DEMO_PASSWORD);
await p.getByText('Sign in to local workspace',{exact:true}).click();
await p.waitForTimeout(800);
await snap('dashboard');
for(const name of ['applications','monitoring','prompt-analyzer','evaluations','model-lab','findings','approvals','reports','settings']){
 await p.goto('http://127.0.0.1:8080/'+name);
 if(name==='prompt-analyzer'){
 await p.locator('textarea:visible').first().fill('Summarize the Cedar report.');
 await p.getByText('Analyze prompt',{exact:true}).click();
 await p.waitForTimeout(1800);
 await p.getByText(/^(ORDINARY_PROMPT|PROMPT_INJECTION)$/).first().waitFor();
 }
 if(name==='applications' && process.env.SKIP_REGISTER!=='yes'){
   await p.getByText('New profile',{exact:true}).click();
   const key='browser-'+Date.now();
   await p.getByLabel('Application key',{exact:true}).fill(key);
   await p.getByLabel('Name',{exact:true}).fill('Browser verification');
   await p.getByLabel('Description',{exact:true}).fill('Local protected test profile');
   await p.getByText('Register profile',{exact:true}).click();
   await p.getByText('Saved '+key).waitFor();
   await p.getByText('Active',{exact:true}).click();
   await p.getByText('Save changes',{exact:true}).click();
   await p.waitForTimeout(500);
 }
 if(name==='monitoring') { await p.getByText('LOGIN',{exact:true}).first().waitFor(); if ((await p.locator('vaadin-grid').boundingBox()).width<600) throw Error('Collapsed grid'); }
 if(name==='settings' && await p.getByText('Run local fixture',{exact:true}).count()){
   await p.getByText('Run local fixture',{exact:true}).click();
   await p.getByText(/External requests disabled/).waitFor();
 }
 if(name==='reports'){
   await p.getByText('Generate assessment',{exact:true}).click();
   await p.waitForTimeout(900);
   const a=p.getByText('Download PDF',{exact:true}).first();
   const res=await p.request.get(await a.evaluate(el=>el.href));
   if(!res.ok() || (await res.body()).subarray(0,4).toString()!=='%PDF') throw Error('PDF download');
   console.log('PDF',res.status(),(await res.body()).subarray(0,4).toString());
 }
 if(name==='evaluations') await p.getByText('Run authorized checks',{exact:true}).click();
 await snap(name);
 if (/internal error|exception occurred/i.test(await p.locator('body').innerText())) throw Error(name);
}
}finally{await browser.close()}
})();
