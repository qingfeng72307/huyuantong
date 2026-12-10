/* Synthetic bridge ONLY for browser verification. Never included in app assets. */
(function () {
  let clock = Date.parse('2026-09-07T07:30:00+08:00');
  const RealDate = Date;
  window.Date = class extends RealDate { constructor(...args) { super(...(args.length ? args : [clock])); } static now() { return clock; } };
  localStorage.clear(); localStorage.setItem('updLastCheck','2026-09-06');
  const status = {bound:true,name:'测试同学',xh:'TEST-ONLY',className:'软件工程测试班',termStart:'2026-09-07',termWeeks:20,termConfirmed:true,ttAt:clock,gradesAt:clock,examsAt:clock};
  const course = {courseName:'高等数学 A',weekday:1,start:1,end:2,weeks:[1,2,3],classroom:'A203',teacher:'陈老师',rawZcd:'1-3周',parity:'NONE',credit:'4',courseType:'必修'};
  const data = {
    '/status':status,'/customCourses':[],'/customWorks':{items:[]},
    '/autoSync':{synced:false},'/updCheck':{upToDate:true},
    '/timetable':{slots:[course,
      {...course,courseName:'设计基础',weekday:3,start:1,end:3,classroom:'艺术楼'},
      {...course,courseName:'计算机基础',weekday:5,start:2,end:3,classroom:'C302'},
      {...course,courseName:'体育',weekday:4,start:4,end:5,classroom:'田径场'},
      {...course,courseName:'大学英语',weekday:6,start:11,end:12,classroom:'B401'}],practice:[{...course,courseName:'实习实践',start:0,end:0,weekday:0}]},
    '/qzStatus':{bound:true},'/ujingStatus':{bound:true},'/yxyStatus':{bound:true},'/cxStatus':{bound:true},'/ujingSendSms':{},
    '/qzBills':{wallet:'86.50',last:{time:'2026-09-07 06:30',money:'1.20'},thisMonth:{label:'9月',sum:3.2},items:[{date:'2026-09-07 06:30',desc:'用水',money:'1.20'}]},
    '/ujingWaterStats':{today:{liters:'2.0',count:3,money:'0.60'},week:{liters:'7.0'},month:{liters:'8.0',money:'2.40'},items:[{time:'2026-09-07 06:30',date:'2026-09-07',money:'0.60',liters:'2.0'}]},
    '/yxyBalance':{total:'42.60',roomName:'测试楼 503',items:[{name:'电费',surplus:'42.60',mdtype:'10404'}]},
    '/qzCache':{json:JSON.stringify({wallet:'19.99',items:[]})}, '/yxyCache':{json:JSON.stringify({total:'11.11',items:[]})},
    '/netStatus':{state:'CAMPUS',detail:'已连接校园网络',hint:'可以使用教务服务'},
    '/sites':{items:[{name:'图书馆',desc:'检索与借阅',emoji:'📚',url:'https://example.test/library'},{name:'教务系统',desc:'教学管理',emoji:'📖',url:'https://example.test/academic'}]},
    '/appearance':{mode:'system',systemDark:false}, '/cacheInfo':{bytes:1024},'/clearCache':{freed:1024},
    '/grades':{gpa:'3.56',items:[{year:'2026',term:'1',courseName:'高等数学',credit:'4',gpa:'3.8',score:'88'}]},
    '/exams':{items:[{courseName:'高等数学',date:'2026-12-30',startTime:'09:00',endTime:'11:00',classroom:'A203',seat:'12',session:'2026-2027-1期末考试'}]},
    '/cxWorks':{readCourses:1,courseCount:1,items:[{title:'阅读报告',course:'大学英语',status:'未交',raw:'截止时间：2026-09-09 18:00'}]},
    '/msgSettings':{balanceAlerts:{wallet:false,utilities:false},balanceNotificationsAllowed:true,syncIntervalMin:60,reminderLeadMin:10,reminderEnabled:true,notificationAllowed:true,channelEnabled:true,exactAllowed:true,termConfirmed:true,timetableAt:clock,syncAttemptAt:clock,syncError:null},
    '/testReminder':{sent:true},'/retryTimetableSync':{},'/updateWidgetData':{},'/sync':{},'/saveSettings':status,
    '/pinWidget':{opened:true},'/openApp':{opened:true},'/yxyLogin':{opened:true},'/openAlipayMini':{opened:true},'/openSite':{opened:true},'/openAtrust':{opened:'app'},'/notificationSettings':{},'/exactAlarmSettings':{},
    '/yxyAreas':{items:[]},'/yxyClearRoom':{},'/bind':status, '/unbind':{}, '/qzUnbind':{}, '/cxUnbind':{}, '/yxyLogout':{}, '/ujingUnbind':{}
  };
  window.fixture = {setTime(value){clock = RealDate.parse(value);},data,calls:[],delays:{},fail:{},pending:[],hold:{},exits:0,confirm:true,unexpected:[],network:[]};
  window.confirm = () => fixture.confirm;
  window.alert = () => {};
  window.fetch = (...args) => { fixture.network.push(String(args[0])); return Promise.reject(new Error('External fetch prohibited in UI fixture')); };
  function api(route,body,id) {
    const args = JSON.parse(body || '{}'); fixture.calls.push({route,args});
    if (!(route in data)) fixture.unexpected.push(route);
    if (route === '/appearance' && args.mode) data[route].mode = args.mode;
    if (route === '/msgSettings' && args.balanceAlertKind) data[route].balanceAlerts[args.balanceAlertKind]=args.enabled;
    else if (route === '/msgSettings') Object.assign(data[route],args);
    if (route === '/saveSettings') Object.assign(status,args,{termConfirmed:true});
    if (route === '/updateWidgetData') data['/customCourses'] = args.customSlots || [];
    if (route === '/unbind') { status.bound=false; data['/timetable']={slots:[]}; }
    const response = fixture.fail[route] ? {ok:false,error:'测试网络失败',kind:fixture.fail[route]} : {ok:true,data:structuredClone(data[route] || {})};
    const deliver = () => window.__api(id, response);
    if (fixture.hold[route]) fixture.pending.push({route,deliver,response});
    else setTimeout(deliver, fixture.delays[route] || 5);
  }
  window.Android = {api}; window.Native = {api}; window.Back = {exitApp() { fixture.exits++; }};
})();
