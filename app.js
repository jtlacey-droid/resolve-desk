'use strict';
const $=id=>document.getElementById(id);
const form=$('ticket-form'), dialog=$('ticket-dialog'), auth=$('auth-form');
let tickets=[],activeId=null,view='tickets',user=null,registering=false,mode='create';
let refreshGeneration=0;
const asClass=value=>value.toLowerCase().replaceAll(' ','-');
const dateLabel=value=>new Date(value).toLocaleString(undefined,{month:'short',day:'numeric',hour:'numeric',minute:'2-digit'});
const staff=()=>user?.role==='ADMIN'||user?.role==='TECHNICIAN';
const admin=()=>user?.role==='ADMIN';
function node(tag,text='',className=''){const el=document.createElement(tag);el.textContent=text;if(className)el.className=className;return el;}
function message(text,error=false){$('notice').textContent=text;$('notice').className=error?'error':'';}
async function request(path,method='GET',data){
  const response=await fetch(path,{method,body:data===undefined?undefined:new URLSearchParams(data),credentials:'same-origin'});
  const payload=await response.json();
  if(!response.ok){if(response.status===401&&user){showAuth();}throw Error(payload.error||'Request failed.');}
  return payload;
}
function theme(enabled){
  document.documentElement.dataset.theme=enabled?'dark':'light';
  $('theme').textContent=enabled?'Light mode':'Dark mode';
  try{localStorage.setItem('resolve-theme',enabled?'dark':'light');}catch{}
}
let remembered=false;try{remembered=localStorage.getItem('resolve-theme')==='dark';}catch{}theme(remembered);
for(const id of ['theme','auth-theme'])$(id).addEventListener('click',()=>theme(document.documentElement.dataset.theme!=='dark'));
function authMode(value){
  registering=value;$('auth-heading').textContent=value?'Create account':'Sign in';$('auth-submit').textContent=value?'Register':'Sign in';
  $('register-name').hidden=!value;auth.elements.name.required=value;auth.elements.password.minLength=value?10:0;
  auth.elements.password.autocomplete=value?'new-password':'current-password';$('auth-switch').textContent=value?'Already have an account? Sign in':'Create an employee account';$('auth-error').textContent='';
}
$('auth-switch').addEventListener('click',()=>authMode(!registering));
document.querySelectorAll('[data-demo]').forEach(b=>b.addEventListener('click',()=>{authMode(false);auth.elements.email.value=b.dataset.demo;auth.elements.password.value='DemoDesk2026!';}));
auth.addEventListener('submit',async e=>{
  e.preventDefault();$('auth-submit').disabled=true;$('auth-error').textContent='';
  try{const u=await request(registering?'/api/register':'/api/login','POST',new FormData(auth));await showWorkspace(u);}
  catch(error){$('auth-error').textContent=error.message;}
  finally{$('auth-submit').disabled=false;}
});
function showAuth(){
  refreshGeneration++;user=null;tickets=[];if(dialog.open)dialog.close();$('workspace').hidden=true;$('auth-screen').hidden=false;auth.reset();authMode(false);
}
async function showWorkspace(u){
  user=u;auth.reset();$('auth-screen').hidden=true;$('workspace').hidden=false;
  $('current-user').textContent=u.name+' · '+u.role.toLowerCase().replace(/^./,s=>s.toUpperCase());
  $('export').hidden=!admin();document.querySelector('[data-view=queue]').hidden=!staff();
  for(const id of ['search','status-filter','priority-filter','category-filter'])$(id).value='';
  $('nav-tickets-label').textContent=staff()?'All tickets':'My tickets';
  changeView('tickets');message('');await refresh();
}
$('logout').addEventListener('click',async()=>{try{await request('/api/logout','POST',{});showAuth();}catch(error){message(error.message,true);}});
$('export').addEventListener('click',()=>{if(admin())location.href='/api/report.csv';});
async function refresh(show=false){
  const generation=++refreshGeneration;
  try{const rows=await request('/api/tickets');if(!user||generation!==refreshGeneration)return;tickets=rows;render();if(show)message('Tickets refreshed.');}
  catch(error){if(user)message(error.message,true);}
}
function changeView(next){
  view=next;
  document.querySelectorAll('.nav').forEach(b=>{b.classList.toggle('active',b.dataset.view===view);if(b.dataset.view===view)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current');});
  const title={analytics:'Analytics',queue:'Unassigned',overdue:'Overdue',tickets:staff()?'All tickets':'My tickets'};
  $('crumb').textContent=title[view];
  $('heading').textContent={analytics:'Support analytics',queue:'Unassigned queue',overdue:'Overdue tickets',tickets:staff()?'Service desk':'My support requests'}[view];
  $('subtitle').textContent={analytics:'Monitor ticket volume and team workload.',queue:'Requests waiting for an assigned technician.',overdue:'Open requests past their resolution deadline.',tickets:'Track and resolve IT support requests.'}[view];
  $('ticket-panel').hidden=view==='analytics';$('analytics').hidden=view!=='analytics';
  $('ticket-title').textContent=view==='queue'?'Unassigned tickets':view==='overdue'?'Overdue tickets':'Ticket queue';
  render();
}
function isOverdue(t){return t.status!=='Resolved'&&Date.now()>=Date.parse(t.deadline);}
function badge(value){return node('span',value,'badge '+asClass(value));}
function stats(){
  $('stat-total').textContent=tickets.length;$('nav-count').textContent=tickets.length;
  $('queue-count').textContent=tickets.filter(t=>t.assignee==='Unassigned'&&t.status!=='Resolved').length;
  const overdue=tickets.filter(isOverdue).length;$('stat-overdue').textContent=overdue;$('overdue-count').textContent=overdue;
  for(const [id,status] of [['stat-open','Open'],['stat-progress','In progress'],['stat-resolved','Resolved']])$(id).textContent=tickets.filter(t=>t.status===status).length;
}
function chart(id,labels,key,items=tickets){
  const container=$(id);container.replaceChildren();
  const counts=labels.map(label=>items.filter(t=>t[key]===label).length);const max=Math.max(1,...counts);
  labels.forEach((label,i)=>{const row=node('div','','bar-row'),track=node('div','','bar-track'),fill=node('div','','bar-fill');
    fill.style.width=(counts[i]/max*100)+'%';track.append(fill);row.append(node('span',label),track,node('b',String(counts[i])));container.append(row);});
}
function render(){
  stats();if(view==='analytics'){chart('status-chart',['Open','In progress','Waiting','Resolved'],'status');chart('priority-chart',['Urgent','High','Medium','Low'],'priority');chart('category-chart',['Hardware','Software','Network','Account','Other'],'category');chart('assignee-chart',['Unassigned','Alex Morgan','Sam Rivera','Taylor Brooks'],'assignee',tickets.filter(t=>t.status!=='Resolved'));return;}
  const q=$('search').value.trim().toLowerCase(),status=$('status-filter').value,priority=$('priority-filter').value,category=$('category-filter').value;
  const list=tickets.filter(t=>(view!=='queue'||(t.assignee==='Unassigned'&&t.status!=='Resolved'))&&(view!=='overdue'||isOverdue(t))&&(!status||t.status===status)&&(!priority||t.priority===priority)&&(!category||t.category===category)&&(!q||[t.id,'HD-'+t.id,t.title,t.requester,t.description].some(x=>String(x).toLowerCase().includes(q))));
  $('results').textContent=list.length+' '+(list.length===1?'ticket':'tickets');$('rows').replaceChildren();$('empty').hidden=list.length>0;
  for(const t of list){
    const row=document.createElement('tr'),issue=node('td','','ticket'),link=node('button',t.title);link.type='button';link.addEventListener('click',()=>openTicket(t.id));
    issue.append(link,node('small','HD-'+t.id+' · '+t.requester));row.append(issue,node('td',t.category));
    for(const value of [t.priority,t.status]){const cell=node('td');cell.append(badge(value));row.append(cell);}
    const deadline=node('td',dateLabel(t.deadline),'deadline'+(isOverdue(t)?' overdue':''));if(isOverdue(t))deadline.append(node('small','Overdue'));
    row.append(node('td',t.assignee),deadline,node('td',dateLabel(t.updated)));
    const action=node('td'),button=node('button','View →','link');button.type='button';button.addEventListener('click',()=>openTicket(t.id));action.append(button);row.append(action);$('rows').append(row);
  }
}
function openTicket(id=null){
  activeId=id;const t=id===null?null:tickets.find(item=>item.id===id);if(id!==null&&!t)return;
  const claim=t&&user.role==='TECHNICIAN'&&t.assignee==='Unassigned';
  const editable=t&&(admin()||user.role==='TECHNICIAN'&&(t.assignee===user.name||claim));
  const noteOnly=t&&user.role==='EMPLOYEE';
  mode=!t?'create':editable?'edit':noteOnly?'note':'read';
  form.reset();$('form-error').textContent='';
  $('dialog-title').textContent=t?'Manage ticket':'Create ticket';$('dialog-id').textContent=t?'HD-'+t.id:'SUPPORT REQUEST';
  $('save').textContent=mode==='create'?'Create ticket':mode==='note'?'Add note':claim?'Claim & save':'Save changes';
  $('save').hidden=mode==='read';$('delete').hidden=!t||!admin();$('status-label').hidden=!t;$('assignee-label').hidden=!t&&!admin();$('edit-fields').hidden=!t;$('note-label').hidden=mode==='read';$('sla-details').hidden=!t;
  for(const key of ['title','category','priority','description'])form.elements[key].disabled=!!t&&!editable;
  form.elements.status.disabled=!editable;form.elements.assignee.disabled=!(admin()||editable);
  form.elements.note.disabled=mode==='read';form.elements.requester.value=t?t.requester:user.name;
  if(t){
    for(const key of ['title','category','priority','assignee','status','description'])form.elements[key].value=t[key];
    if(claim)form.elements.assignee.value=user.name;
    if(user.role==='TECHNICIAN'&&editable)form.elements.assignee.disabled=true;
    $('sla-details').textContent='Resolution deadline: '+dateLabel(t.deadline)+(isOverdue(t)?' · OVERDUE':t.status==='Resolved'?' · Resolved':'');
    $('history').replaceChildren();for(const event of [...t.history].reverse()){const li=node('li',event.text);li.append(node('small',dateLabel(event.time)));$('history').append(li);}
  }
  dialog.showModal();(mode==='note'?form.elements.note:form.elements.title).focus();
}
form.addEventListener('submit',async event=>{
  event.preventDefault();if(mode==='read')return;$('save').disabled=true;$('form-error').textContent='';
  try{
    if(mode==='note')await request('/api/tickets/'+activeId+'/notes','POST',{note:form.elements.note.value});
    else{const data=new FormData(form);if(mode==='edit')data.set('assignee',form.elements.assignee.value);await request(mode==='edit'?'/api/tickets/'+activeId:'/api/tickets',mode==='edit'?'PUT':'POST',data);}
    dialog.close();message(mode==='create'?'Ticket created.':mode==='note'?'Note added.':'Ticket updated.');await refresh();
  }catch(error){$('form-error').textContent=error.message;}finally{$('save').disabled=false;}
});
$('delete').addEventListener('click',async()=>{if(activeId===null||!admin()||!confirm('Delete this ticket and its activity history? This cannot be undone.'))return;try{await request('/api/tickets/'+activeId,'DELETE');dialog.close();message('Ticket deleted.');await refresh();}catch(error){$('form-error').textContent=error.message;}});
for(const id of ['close','cancel'])$(id).addEventListener('click',()=>dialog.close());
$('new-ticket').addEventListener('click',()=>openTicket());$('refresh').addEventListener('click',()=>refresh(true));$('search').addEventListener('input',render);
for(const id of ['status-filter','priority-filter','category-filter'])$(id).addEventListener('change',render);
$('clear').addEventListener('click',()=>{for(const id of ['search','status-filter','priority-filter','category-filter'])$(id).value='';render();});
document.querySelectorAll('.nav').forEach(b=>b.addEventListener('click',()=>changeView(b.dataset.view)));
setInterval(()=>{if(user)render();},30000);
request('/api/me').then(showWorkspace).catch(()=>showAuth());
