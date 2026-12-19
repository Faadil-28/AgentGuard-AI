const {chromium}=require('../.tools/browser/node_modules/playwright-core');
const base = 'http://127.0.0.1:8080/';
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 async function login(name, page) {
   const p = await browser.newPage({viewport:{width:1440,height:1050}});
   p.setDefaultTimeout(10000);
   await p.goto(base+'login');
   await p.getByLabel('Username',{exact:true}).fill(name);
   await p.locator('input[type=password]').fill(process.env.AGENTGUARD_DEMO_PASSWORD);
   await p.getByText('Sign in to local workspace',{exact:true}).click();
   await p.getByText('Security dashboard',{exact:true}).waitFor();
   await p.goto(base+page);
   return p;
 }
 try {
   const maya = await login('maya','applications');
   await maya.getByText('Count documents',{exact:true}).click();
   await maya.getByText(/Authorized documents · 1/).waitFor();
   await maya.getByText('Request manifest',{exact:true}).click();
   const id=(await maya.getByText(/Pending review · Request/).innerText()).match(/\d+$/)[0];
   console.log('requested',id);
   const reviewer=await login('reviewer','approvals');
   await reviewer.getByText(id,{exact:true}).first().click();
   await reviewer.getByText('Review selected',{exact:true}).click();
   await reviewer.getByText('Approve',{exact:true}).click();
   await reviewer.getByText(/accepted the approved decision/).waitFor();
   await maya.getByLabel('Approved request ID',{exact:true}).fill(id);
   await maya.keyboard.press("Tab");
   await maya.getByText('Use approval',{exact:true}).click();
   await maya.getByText(/Document IDs · .*C1/).waitFor();
   await maya.screenshot({path:'screenshots/tool-authorization.png',fullPage:true});
   console.log('reviewed and executed',id);
   await maya.getByText('Use approval',{exact:true}).click();
   await maya.getByText(/Document IDs · .*C1/).waitFor({state:'hidden'});
   await maya.getByText(/HTTP 403/).waitFor();
   console.log('replay response', (await maya.locator('body').innerText()).slice(-100));
 } finally {await browser.close()}
})();
